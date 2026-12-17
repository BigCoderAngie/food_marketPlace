package na.eat.marketplace.config;

import na.eat.marketplace.domain.Category;
import na.eat.marketplace.domain.FoodItem;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Stock food photos for templates: ${@photos.food(f)}. Dishes without their own photo fall back to a
 * photo of their category so the shop never shows empty tiles.
 */
@Component("photos")
public class Photos {

    private static final Map<String, String> CATEGORY = Map.of(
            "traditional", "1585937421612-70a008356fbe",
            "kapana-braai", "1555939594-58d7cb561ad1",
            "vetkoek-fat-cakes", "1606755962773-d324e0a13086",
            "lunch-meals", "1504674900247-0877df9cc836",
            "fish-seafood", "1519708227418-c8fd9a32b7a2",
            "bakery-sweets", "1517433670267-08bbd4be890f",
            "vegetarian", "1512621776951-a57141f2eefd",
            "drinks", "1600271886742-f049cd451bba");

    private static final String DEFAULT = "1546069901-ba9599a7e63c";

    /** An Unsplash photo by id, cropped to a size that stays light on slow connections. */
    public static String unsplash(String id) {
        return "https://images.unsplash.com/photo-" + id + "?w=640&q=70&auto=format&fit=crop";
    }

    public String category(Category c) {
        String id = c == null ? null : CATEGORY.get(c.getSlug());
        return unsplash(id != null ? id : DEFAULT);
    }

    public String food(FoodItem f) {
        return f.getPhotoPath() != null ? f.getPhotoPath() : category(f.getCategory());
    }
}
