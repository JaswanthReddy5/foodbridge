package com.foodbridge;

import com.foodbridge.Models.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/** All data access is plain, hand-written SQL through Spring JDBC. */
@Repository
public class FoodRepository {

    /** Rough estimate: 1 meal ~ 0.4 kg food, ~2.5 kg CO2e per kg of food waste avoided. */
    static final double CO2_KG_PER_MEAL = 1.0;

    private final NamedParameterJdbcTemplate db;

    public FoodRepository(NamedParameterJdbcTemplate db) {
        this.db = db;
    }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }

    private static Instant inst(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    private static final String LISTING_SELECT = """
            SELECT l.id, l.title, l.category, l.meals, l.area, l.status, l.created_at, l.expires_at,
                   d.name AS donor_name, d.donor_type,
                   c.ngo_name, c.claimed_at, c.picked_up_at
              FROM listings l
              JOIN donors d      ON d.id = l.donor_id
              LEFT JOIN claims c ON c.listing_id = l.id
            """;

    private static final RowMapper<Listing> LISTING_MAPPER = (rs, n) -> new Listing(
            rs.getLong("id"), rs.getString("title"), rs.getString("category"), rs.getInt("meals"),
            rs.getString("area"), rs.getString("status"), inst(rs, "created_at"), inst(rs, "expires_at"),
            rs.getString("donor_name"), rs.getString("donor_type"),
            rs.getString("ngo_name"), inst(rs, "claimed_at"), inst(rs, "picked_up_at"));

    /** Flip every AVAILABLE listing whose pickup window has passed to EXPIRED. */
    public int expireOld() {
        return db.update("UPDATE listings SET status = 'EXPIRED' WHERE status = 'AVAILABLE' AND expires_at < :now",
                new MapSqlParameterSource("now", ts(Instant.now())));
    }

    public List<Listing> findListings(String status, String area, String query) {
        expireOld();
        StringBuilder sql = new StringBuilder(LISTING_SELECT).append(" WHERE 1 = 1");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (status != null && !status.isBlank()) {
            sql.append(" AND l.status = :status");
            p.addValue("status", status.toUpperCase());
        }
        if (area != null && !area.isBlank()) {
            sql.append(" AND LOWER(l.area) = LOWER(:area)");
            p.addValue("area", area.trim());
        }
        if (query != null && !query.isBlank()) {
            sql.append(" AND (LOWER(l.title) LIKE :q OR LOWER(d.name) LIKE :q)");
            p.addValue("q", "%" + query.trim().toLowerCase() + "%");
        }
        // Available first, soonest-expiring first; then everything else newest first.
        sql.append("""
                 ORDER BY CASE l.status WHEN 'AVAILABLE' THEN 0 WHEN 'CLAIMED' THEN 1 WHEN 'PICKED_UP' THEN 2 ELSE 3 END,
                          CASE WHEN l.status = 'AVAILABLE' THEN l.expires_at END ASC,
                          l.created_at DESC
                 LIMIT 100
                """);
        return db.query(sql.toString(), p, LISTING_MAPPER);
    }

    public Optional<Listing> findListing(long id) {
        return db.query(LISTING_SELECT + " WHERE l.id = :id", new MapSqlParameterSource("id", id), LISTING_MAPPER)
                .stream().findFirst();
    }

    /** Find a donor by name or create one (upsert by unique name). */
    long donorId(String name, String type, String area, Instant now) {
        List<Long> ids = db.queryForList("SELECT id FROM donors WHERE LOWER(name) = LOWER(:name)",
                new MapSqlParameterSource("name", name.trim()), Long.class);
        if (!ids.isEmpty()) return ids.get(0);
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.update("INSERT INTO donors (name, donor_type, area, created_at) VALUES (:name, :type, :area, :now)",
                new MapSqlParameterSource().addValue("name", name.trim()).addValue("type", type)
                        .addValue("area", area.trim()).addValue("now", ts(now)),
                kh, new String[]{"id"});
        return kh.getKey().longValue();
    }

    @Transactional
    public long createListing(NewListing in) {
        return insertListing(in.donorName(), in.donorType(), in.area(), in.title(), in.category(), in.meals(),
                Instant.now(), Instant.now().plus(in.hoursValid(), ChronoUnit.HOURS), "AVAILABLE");
    }

    long insertListing(String donor, String donorType, String area, String title, String category, int meals,
                       Instant createdAt, Instant expiresAt, String status) {
        long donorId = donorId(donor, donorType, area, createdAt);
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        db.update("""
                INSERT INTO listings (donor_id, title, category, meals, area, status, created_at, expires_at)
                VALUES (:donor, :title, :cat, :meals, :area, :status, :created, :expires)
                """, new MapSqlParameterSource()
                .addValue("donor", donorId).addValue("title", title.trim()).addValue("cat", category)
                .addValue("meals", meals).addValue("area", area.trim()).addValue("status", status)
                .addValue("created", ts(createdAt)).addValue("expires", ts(expiresAt)), kh, new String[]{"id"});
        return kh.getKey().longValue();
    }

    /**
     * Claim atomically: the conditional UPDATE only succeeds for one NGO even if two click at the same time.
     * @return true if this caller won the claim
     */
    @Transactional
    public boolean claim(long listingId, String ngoName, String phone) {
        Instant now = Instant.now();
        int updated = db.update("""
                UPDATE listings SET status = 'CLAIMED'
                 WHERE id = :id AND status = 'AVAILABLE' AND expires_at >= :now
                """, new MapSqlParameterSource("id", listingId).addValue("now", ts(now)));
        if (updated == 0) return false;
        db.update("INSERT INTO claims (listing_id, ngo_name, ngo_phone, claimed_at) VALUES (:id, :ngo, :phone, :now)",
                new MapSqlParameterSource("id", listingId).addValue("ngo", ngoName.trim())
                        .addValue("phone", phone.trim()).addValue("now", ts(now)));
        return true;
    }

    @Transactional
    public boolean markPickedUp(long listingId) {
        Instant now = Instant.now();
        int updated = db.update("UPDATE listings SET status = 'PICKED_UP' WHERE id = :id AND status = 'CLAIMED'",
                new MapSqlParameterSource("id", listingId));
        if (updated == 0) return false;
        db.update("UPDATE claims SET picked_up_at = :now WHERE listing_id = :id",
                new MapSqlParameterSource("id", listingId).addValue("now", ts(now)));
        return true;
    }

    public Stats stats() {
        expireOld();
        return db.queryForObject("""
                SELECT
                  COALESCE(SUM(CASE WHEN status = 'PICKED_UP' THEN meals END), 0) AS rescued,
                  COALESCE(SUM(CASE WHEN status = 'AVAILABLE' THEN meals END), 0) AS available,
                  COUNT(CASE WHEN status = 'AVAILABLE' THEN 1 END)                AS active,
                  COALESCE(SUM(CASE WHEN status = 'EXPIRED' THEN meals END), 0)   AS expired,
                  (SELECT COUNT(*) FROM donors)                                   AS donors,
                  (SELECT COUNT(DISTINCT LOWER(ngo_name)) FROM claims)            AS ngos
                FROM listings
                """, new MapSqlParameterSource(), (rs, n) -> new Stats(
                rs.getLong("rescued"), rs.getLong("available"), rs.getLong("active"), rs.getLong("donors"),
                rs.getLong("ngos"), rs.getLong("rescued") * CO2_KG_PER_MEAL, rs.getLong("expired")));
    }

    public List<LeaderRow> leaderboard() {
        return db.query("""
                SELECT d.name, d.donor_type, SUM(l.meals) AS meals, COUNT(*) AS listings
                  FROM donors d
                  JOIN listings l ON l.donor_id = d.id
                 WHERE l.status IN ('CLAIMED', 'PICKED_UP')
                 GROUP BY d.id, d.name, d.donor_type
                 ORDER BY meals DESC, listings DESC
                 LIMIT 5
                """, new MapSqlParameterSource(), (rs, n) -> new LeaderRow(
                rs.getString("name"), rs.getString("donor_type"), rs.getLong("meals"), rs.getLong("listings")));
    }

    public List<CategoryRow> mealsByCategory() {
        return db.query("""
                SELECT category, SUM(meals) AS meals
                  FROM listings
                 WHERE status IN ('CLAIMED', 'PICKED_UP')
                 GROUP BY category
                 ORDER BY meals DESC
                """, new MapSqlParameterSource(), (rs, n) -> new CategoryRow(rs.getString("category"), rs.getLong("meals")));
    }

    public List<AreaRow> areas() {
        return db.query("""
                SELECT area,
                       COALESCE(SUM(CASE WHEN status = 'AVAILABLE' THEN meals END), 0) AS available,
                       COALESCE(SUM(CASE WHEN status = 'PICKED_UP' THEN meals END), 0) AS rescued
                  FROM listings
                 GROUP BY area
                 ORDER BY area
                """, new MapSqlParameterSource(), (rs, n) -> new AreaRow(
                rs.getString("area"), rs.getLong("available"), rs.getLong("rescued")));
    }

    public long countListings() {
        Long c = db.queryForObject("SELECT COUNT(*) FROM listings", new MapSqlParameterSource(), Long.class);
        return c == null ? 0 : c;
    }

    void insertClaim(long listingId, String ngo, String phone, Instant claimedAt, Instant pickedUpAt) {
        db.update("""
                INSERT INTO claims (listing_id, ngo_name, ngo_phone, claimed_at, picked_up_at)
                VALUES (:id, :ngo, :phone, :claimed, :picked)
                """, new MapSqlParameterSource("id", listingId).addValue("ngo", ngo).addValue("phone", phone)
                .addValue("claimed", ts(claimedAt)).addValue("picked", ts(pickedUpAt)));
    }
}
