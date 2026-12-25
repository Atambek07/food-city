package kg.foodcity.core.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.GenericMultipleBarcodeReader;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import kg.foodcity.core.TestcontainersConfiguration;
import kg.foodcity.core.auth.AppUserRepository;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

/** QR-PDF столов (ТЗ §6.13, С9, §11 GET /api/admin/tables/qr.pdf): карточки по 4 на лист A4. */
@SpringBootTest(properties = "app.frontend-origin=https://foodcity.test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TableQrPdfApiTest {

    private static final String URL = "/api/admin/tables/qr.pdf";

    @Autowired
    MockMvc mvc;

    @Autowired
    DiningTableRepository tableRepository;

    @Autowired
    HallRepository hallRepository;

    @Autowired
    AppUserRepository userRepository;

    Long hall1;
    Long hall2;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        tableRepository.deleteAll();
        hallRepository.deleteAll();
        hall1 = saveHall(1);
        hall2 = saveHall(2);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void activeTablesFourPerPageWithWorkingQr() throws Exception {
        for (int i = 1; i <= 5; i++) {
            saveTable(hall1, "1-0" + i, "token1-0" + i + "-abcdefghijklmnopqrstu", true);
        }
        saveTable(hall1, "1-09", "token1-09-off-abcdefghijklmnopqr", false);

        byte[] pdf = mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"food-city-qr.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).as("5 столов по 4 на лист").isEqualTo(2);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("1-01", "1-05", "1 этаж", "Отсканируйте, чтобы заказать к столу",
                    "Столго буйрутма берүү үчүн сканерлеңиз");
            assertThat(text).as("выключенный стол не печатаем").doesNotContain("1-09");
            assertThat(qrTexts(doc, 0)).containsExactlyInAnyOrder(
                    "https://foodcity.test/t/token1-01-abcdefghijklmnopqrstu",
                    "https://foodcity.test/t/token1-02-abcdefghijklmnopqrstu",
                    "https://foodcity.test/t/token1-03-abcdefghijklmnopqrstu",
                    "https://foodcity.test/t/token1-04-abcdefghijklmnopqrstu");
        }
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void hallFilterAndEmptyList() throws Exception {
        saveTable(hall1, "1-01", "token1-01-abcdefghijklmnopqrstuv", true);
        saveTable(hall2, "2-01", "token2-01-abcdefghijklmnopqrstuv", true);

        try (PDDocument doc = Loader.loadPDF(pdf(URL + "?hallId=" + hall2))) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("2-01").doesNotContain("1-01");
        }
        tableRepository.deleteAll();
        try (PDDocument doc = Loader.loadPDF(pdf(URL))) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(doc)).contains("Нет активных столов");
        }
    }

    @Test
    void onlyAdmin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "CASHIER")
    void cashierIsForbidden() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isForbidden());
    }

    private byte[] pdf(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    private static Set<String> qrTexts(PDDocument doc, int page) throws Exception {
        BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(page, 150);
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        Result[] results = new GenericMultipleBarcodeReader(new MultiFormatReader()).decodeMultiple(bitmap);
        return Arrays.stream(results).map(Result::getText).collect(Collectors.toSet());
    }

    private Long saveHall(int floor) {
        Hall hall = new Hall();
        hall.setNameKg(floor + "-кабат");
        hall.setNameRu(floor + " этаж");
        hall.setFloor((short) floor);
        return hallRepository.save(hall).getId();
    }

    private void saveTable(Long hallId, String number, String token, boolean active) {
        DiningTable table = new DiningTable();
        table.setHallId(hallId);
        table.setNumber(number);
        table.setCapacity(4);
        table.setQrToken(token);
        table.setActive(active);
        tableRepository.save(table);
    }
}
