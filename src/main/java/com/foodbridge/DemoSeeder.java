package com.foodbridge;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Fills an empty database with realistic demo data, timed relative to "now" so the demo always looks live. */
@Component
public class DemoSeeder implements ApplicationRunner {

    private final FoodRepository repo;

    public DemoSeeder(FoodRepository repo) {
        this.repo = repo;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (repo.countListings() > 0) return;
        Instant now = Instant.now();

        // Live, available listings (expire in the next few hours)
        add("Paradise Biryani House", "RESTAURANT", "Kukatpally", "Veg biryani + raita, packed in boxes", "VEG", 40, now, -1, 3, "AVAILABLE");
        add("Sunrise Boys Hostel", "HOSTEL", "Ameerpet", "Dal, rice and mixed veg curry", "VEG", 65, now, -2, 2, "AVAILABLE");
        add("Golden Crust Bakery", "BAKERY", "Madhapur", "Bread loaves and buns (baked today)", "BAKERY", 30, now, -1, 6, "AVAILABLE");
        add("Sharma Wedding Hall", "EVENT", "Gachibowli", "Chicken curry, rotis and jeera rice", "NON_VEG", 120, now, 0, 4, "AVAILABLE");
        add("Fresh Mart Store", "RESTAURANT", "Kondapur", "Bananas and apples, slightly bruised", "FRUITS", 25, now, -3, 8, "AVAILABLE");
        add("Reddy Family", "HOUSEHOLD", "Miyapur", "Upma and idlis from a family function", "VEG", 15, now, 0, 1, "AVAILABLE");

        // Claimed, waiting for pickup
        long a = add("Spice Route Kitchen", "RESTAURANT", "Madhapur", "Paneer curry and naan", "VEG", 35, now, -3, 2, "CLAIMED");
        repo.insertClaim(a, "Robin Hood Army", "9876543210", now.minus(40, ChronoUnit.MINUTES), null);
        long b = add("Sharma Wedding Hall", "EVENT", "Gachibowli", "Sweets and pulao", "VEG", 80, now, -4, 1, "CLAIMED");
        repo.insertClaim(b, "Feeding India", "9123456780", now.minus(20, ChronoUnit.MINUTES), null);

        // Already rescued (history for stats and leaderboard)
        rescued("Paradise Biryani House", "RESTAURANT", "Kukatpally", "Chicken biryani", "NON_VEG", 90, now, 26, "Robin Hood Army");
        rescued("Sunrise Boys Hostel", "HOSTEL", "Ameerpet", "Sambar rice", "VEG", 70, now, 30, "Annam Foundation");
        rescued("Golden Crust Bakery", "BAKERY", "Madhapur", "Cakes and pastries", "BAKERY", 45, now, 50, "Feeding India");
        rescued("Sharma Wedding Hall", "EVENT", "Gachibowli", "Full veg meals", "VEG", 150, now, 72, "No Food Waste");
        rescued("Spice Route Kitchen", "RESTAURANT", "Madhapur", "Egg fried rice", "NON_VEG", 40, now, 20, "Robin Hood Army");
        rescued("Fresh Mart Store", "RESTAURANT", "Kondapur", "Seasonal fruits", "FRUITS", 30, now, 10, "Annam Foundation");
        rescued("Green Leaf Caterers", "EVENT", "Kondapur", "Rice, dal and dry rations", "DRY", 60, now, 96, "No Food Waste");

        // Missed opportunity, to show why speed matters
        add("Green Leaf Caterers", "EVENT", "Kondapur", "Leftover curd rice", "VEG", 25, now, -30, -26, "EXPIRED");
    }

    private long add(String donor, String type, String area, String title, String cat, int meals,
                     Instant now, int createdOffsetH, int expiresOffsetH, String status) {
        return repo.insertListing(donor, type, area, title, cat, meals,
                now.plus(createdOffsetH, ChronoUnit.HOURS), now.plus(expiresOffsetH, ChronoUnit.HOURS), status);
    }

    private void rescued(String donor, String type, String area, String title, String cat, int meals,
                         Instant now, int hoursAgo, String ngo) {
        Instant created = now.minus(hoursAgo, ChronoUnit.HOURS);
        long id = repo.insertListing(donor, type, area, title, cat, meals, created, created.plus(4, ChronoUnit.HOURS), "PICKED_UP");
        repo.insertClaim(id, ngo, "9000000000", created.plus(30, ChronoUnit.MINUTES), created.plus(90, ChronoUnit.MINUTES));
    }
}
