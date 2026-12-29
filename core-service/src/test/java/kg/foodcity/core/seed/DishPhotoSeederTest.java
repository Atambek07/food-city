package kg.foodcity.core.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import kg.foodcity.core.category.Category;
import kg.foodcity.core.category.CategoryRepository;
import kg.foodcity.core.dish.Dish;
import kg.foodcity.core.dish.DishRepository;
import kg.foodcity.core.file.FileStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

/** Фото-примеры: ставятся только блюдам без фото, каждому — своя копия файла. */
class DishPhotoSeederTest {

    /** Минимальный заголовок WebP: RIFF....WEBP — по нему FileStorage узнаёт формат. */
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    @TempDir
    Path seedDir;

    @TempDir
    Path filesDir;

    private final CategoryRepository categoryRepository = mock(CategoryRepository.class);
    private final DishRepository dishRepository = mock(DishRepository.class);

    @Test
    void attachesSamplePhotoOnlyToDishesWithoutPhoto() throws IOException {
        Path photos = Files.createDirectories(seedDir.resolve("photos"));
        Files.write(photos.resolve("borsch.webp"), WEBP);
        Files.writeString(photos.resolve("index.json"), """
                {"Супы|Борщ": "borsch.webp", "Супы|Мастава": "missing.webp"}""");
        when(categoryRepository.findAll()).thenReturn(List.of(category(5L, "Супы")));
        Dish kese = dish(1L, 5L, "Борщ", null);
        Dish tezTez = dish(2L, 5L, "Борщ", null);
        Dish ownPhoto = dish(3L, 5L, "Борщ", "/files/dishes/real.jpg");
        Dish noFile = dish(4L, 5L, "Мастава", null);
        Dish notInIndex = dish(5L, 5L, "Рамен", null);
        when(dishRepository.findAll()).thenReturn(List.of(kese, tezTez, ownPhoto, noFile, notInIndex));

        seeder().attach();

        assertThat(kese.getImageUrl()).isEqualTo("/files/dishes/sample-1.webp");
        assertThat(tezTez.getImageUrl()).isEqualTo("/files/dishes/sample-2.webp");
        assertThat(ownPhoto.getImageUrl()).isEqualTo("/files/dishes/real.jpg");
        assertThat(noFile.getImageUrl()).isNull();
        assertThat(notInIndex.getImageUrl()).isNull();
        // своя копия у каждого блюда: замена фото у одного не удалит картинку у другого
        assertThat(filesDir.resolve("dishes/sample-1.webp")).exists();
        assertThat(filesDir.resolve("dishes/sample-2.webp")).exists();
    }

    @Test
    void copiesThumbnailAlsoForDishesThatAlreadyHaveTheSample() throws IOException {
        Path photos = Files.createDirectories(seedDir.resolve("photos"));
        Files.write(photos.resolve("borsch.webp"), WEBP);
        Files.write(photos.resolve("borsch-t.webp"), WEBP);
        Files.writeString(photos.resolve("index.json"), """
                {"Супы|Борщ": "borsch.webp"}""");
        when(categoryRepository.findAll()).thenReturn(List.of(category(5L, "Супы")));
        Dish fresh = dish(1L, 5L, "Борщ", null);
        Dish seededBefore = dish(2L, 5L, "Борщ", "/files/dishes/sample-2.webp");
        Dish ownPhoto = dish(3L, 5L, "Борщ", "/files/dishes/real.jpg");
        when(dishRepository.findAll()).thenReturn(List.of(fresh, seededBefore, ownPhoto));

        seeder().attach();

        // миниатюра для строки меню: на проде фото-примеры уже стоят, а миниатюр ещё нет
        assertThat(filesDir.resolve("dishes/sample-1-t.webp")).exists();
        assertThat(filesDir.resolve("dishes/sample-2-t.webp")).exists();
        assertThat(filesDir.resolve("dishes/sample-3-t.webp")).doesNotExist();
        assertThat(seededBefore.getImageUrl()).isEqualTo("/files/dishes/sample-2.webp");
    }

    @Test
    void withoutIndexDoesNothing() {
        Dish dish = dish(1L, 5L, "Борщ", null);
        when(dishRepository.findAll()).thenReturn(List.of(dish));

        seeder().attach();

        assertThat(dish.getImageUrl()).isNull();
    }

    private DishPhotoSeeder seeder() {
        return new DishPhotoSeeder(new ObjectMapper(), categoryRepository, dishRepository,
                new FileStorage(filesDir.toString()), seedDir.toString());
    }

    private static Category category(Long id, String nameRu) {
        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", id);
        category.setNameRu(nameRu);
        return category;
    }

    private static Dish dish(Long id, Long categoryId, String nameRu, String imageUrl) {
        Dish dish = new Dish();
        ReflectionTestUtils.setField(dish, "id", id);
        dish.setCategoryId(categoryId);
        dish.setNameRu(nameRu);
        dish.setImageUrl(imageUrl);
        return dish;
    }
}
