package kg.foodcity.core.dish;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Блюдо в меню точки (ТЗ §6.2). Одинаковые блюда двух точек — отдельные записи со своими ценами.
 * Точку задаёт только сервер — из токена менеджера; категория должна быть той же точки.
 */
@Entity
@Table(name = "dish")
public class Dish {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "venue_id", nullable = false)
    private Long venueId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(name = "name_kg", nullable = false)
    private String nameKg;

    @Column(name = "name_ru", nullable = false)
    private String nameRu;

    @Column(name = "description_kg")
    private String descriptionKg;

    @Column(name = "description_ru")
    private String descriptionRu;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "allergens", nullable = false)
    private List<String> allergens = new ArrayList<>();

    @Column(name = "ingredients_kg", length = 1000)
    private String ingredientsKg;

    @Column(name = "ingredients_ru", length = 1000)
    private String ingredientsRu;

    @Column(name = "is_new", nullable = false)
    private boolean newDish;

    @Column(name = "is_recommended", nullable = false)
    private boolean recommended;

    @Column(name = "image_url")
    private String imageUrl;

    // деньги — только BigDecimal (не double): 350.10 хранится точно, без 350.0999999
    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Column(name = "weight")
    private String weight;

    @Column(name = "prep_minutes", nullable = false)
    private int prepMinutes;

    // PostgreSQL text[]: Hibernate сам превращает массив в List и обратно
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "tags", nullable = false)
    private List<String> tags = new ArrayList<>();

    @Column(name = "available", nullable = false)
    private boolean available = true;

    @Column(name = "available_from")
    private LocalTime availableFrom;

    @Column(name = "available_to")
    private LocalTime availableTo;

    /**
     * Оптимистичная блокировка: Hibernate увеличивает version при каждом UPDATE и проверяет, что строку
     * не изменил кто-то другой. Два менеджера правят одно блюдо — второй получает 409, а не тихо затирает первого.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public Long getId() {
        return id;
    }

    public Long getVenueId() {
        return venueId;
    }

    public void setVenueId(Long venueId) {
        this.venueId = venueId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getNameKg() {
        return nameKg;
    }

    public void setNameKg(String nameKg) {
        this.nameKg = nameKg;
    }

    public String getNameRu() {
        return nameRu;
    }

    public void setNameRu(String nameRu) {
        this.nameRu = nameRu;
    }

    public String getDescriptionKg() {
        return descriptionKg;
    }

    public void setDescriptionKg(String descriptionKg) {
        this.descriptionKg = descriptionKg;
    }

    public String getDescriptionRu() {
        return descriptionRu;
    }

    public void setDescriptionRu(String descriptionRu) {
        this.descriptionRu = descriptionRu;
    }

    public List<String> getAllergens() {
        return allergens;
    }

    public void setAllergens(List<String> allergens) {
        this.allergens = allergens;
    }

    public String getIngredientsKg() {
        return ingredientsKg;
    }

    public void setIngredientsKg(String ingredientsKg) {
        this.ingredientsKg = ingredientsKg;
    }

    public String getIngredientsRu() {
        return ingredientsRu;
    }

    public void setIngredientsRu(String ingredientsRu) {
        this.ingredientsRu = ingredientsRu;
    }

    public boolean isNewDish() {
        return newDish;
    }

    public void setNewDish(boolean newDish) {
        this.newDish = newDish;
    }

    public boolean isRecommended() {
        return recommended;
    }

    public void setRecommended(boolean recommended) {
        this.recommended = recommended;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getWeight() {
        return weight;
    }

    public void setWeight(String weight) {
        this.weight = weight;
    }

    public int getPrepMinutes() {
        return prepMinutes;
    }

    public void setPrepMinutes(int prepMinutes) {
        this.prepMinutes = prepMinutes;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public LocalTime getAvailableFrom() {
        return availableFrom;
    }

    public void setAvailableFrom(LocalTime availableFrom) {
        this.availableFrom = availableFrom;
    }

    public LocalTime getAvailableTo() {
        return availableTo;
    }

    public void setAvailableTo(LocalTime availableTo) {
        this.availableTo = availableTo;
    }

    public Long getVersion() {
        return version;
    }
}
