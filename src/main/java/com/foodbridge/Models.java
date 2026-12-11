package com.foodbridge;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** DTOs shared by the controller and repository. */
public final class Models {
    private Models() {}

    public static final List<String> DONOR_TYPES = List.of("RESTAURANT", "HOSTEL", "EVENT", "HOUSEHOLD", "BAKERY");
    public static final List<String> CATEGORIES = List.of("VEG", "NON_VEG", "BAKERY", "FRUITS", "DRY");

    public record Listing(long id, String title, String category, int meals, String area, String status,
                          Instant createdAt, Instant expiresAt,
                          String donorName, String donorType,
                          String ngoName, Instant claimedAt, Instant pickedUpAt) {}

    public record NewListing(
            @NotBlank @Size(max = 120) String donorName,
            @NotBlank String donorType,
            @NotBlank @Size(max = 80) String area,
            @NotBlank @Size(max = 160) String title,
            @NotBlank String category,
            @Min(1) @Max(5000) int meals,
            @Min(1) @Max(48) int hoursValid) {}

    public record ClaimRequest(
            @NotBlank @Size(max = 120) String ngoName,
            @NotBlank @Pattern(regexp = "[0-9+\\- ]{7,20}", message = "must be a valid phone number") String phone) {}

    public record Stats(long mealsRescued, long mealsAvailable, long activeListings, long donors,
                        long ngos, double co2SavedKg, long mealsExpired) {}

    public record LeaderRow(String donorName, String donorType, long mealsDonated, long listings) {}

    public record CategoryRow(String category, long meals) {}

    public record AreaRow(String area, long available, long rescued) {}
}
