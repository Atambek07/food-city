package kg.foodcity.core.table;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kg.foodcity.core.common.config.AppProperties;
import kg.foodcity.core.hall.Hall;
import kg.foodcity.core.hall.HallRepository;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * QR-PDF столов для печати (ТЗ §6.13, С9, AT-14b-qrpdf): A4, 4 карточки на лист (2×2, линии отреза).
 * На карточке — «Food City», номер стола, зал, подсказка RU/KG и QR на {@code {origin}/t/{qrToken}} (как QrDialog
 * на фронте). QR рисуется векторными квадратами — чёткий при любой печати. Шрифт DejaVu встроен: в стандартных
 * шрифтах PDF нет кириллицы.
 */
@Service
@Transactional(readOnly = true)
public class QrPdfService {

    private static final float CARD_W = PDRectangle.A4.getWidth() / 2;
    private static final float CARD_H = PDRectangle.A4.getHeight() / 2;
    private static final float QR_SIZE = 190;
    private static final Color BRAND = new Color(0x76, 0x1E, 0x37);
    private static final String HINT_RU = "Отсканируйте, чтобы заказать к столу";
    private static final String HINT_KG = "Столго буйрутма берүү үчүн сканерлеңиз";

    private final DiningTableRepository tableRepository;
    private final HallRepository hallRepository;
    private final String frontendOrigin;

    public QrPdfService(DiningTableRepository tableRepository, HallRepository hallRepository,
            AppProperties app) {
        String frontendOrigin = app.frontendOrigin();
        this.tableRepository = tableRepository;
        this.hallRepository = hallRepository;
        this.frontendOrigin = frontendOrigin.replaceAll("/+$", "");
    }

    /** Активные столы (все или одного зала), по залу и номеру. Нет столов — один лист «Нет активных столов». */
    public byte[] render(Long hallId) {
        List<DiningTable> tables = (hallId == null
                ? tableRepository.findAllByOrderByHallIdAscNumberAsc()
                : tableRepository.findAllByHallIdOrderByNumberAsc(hallId))
                .stream().filter(DiningTable::isActive).toList();
        Map<Long, Hall> halls = hallRepository.findAllById(tables.stream().map(DiningTable::getHallId).toList())
                .stream().collect(Collectors.toMap(Hall::getId, Function.identity()));
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont regular = font(doc, "/fonts/DejaVuSans.ttf");
            PDFont bold = font(doc, "/fonts/DejaVuSans-Bold.ttf");
            if (tables.isEmpty()) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    centered(cs, bold, 18, "Нет активных столов", PDRectangle.A4.getWidth() / 2,
                            PDRectangle.A4.getHeight() / 2);
                }
            }
            for (int i = 0; i < tables.size(); i += 4) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cutLines(cs);
                    for (int k = 0; k < 4 && i + k < tables.size(); k++) {
                        // порядок карточек: слева направо, сверху вниз
                        float x = (k % 2) * CARD_W;
                        float y = (k < 2 ? 1 : 0) * CARD_H;
                        DiningTable table = tables.get(i + k);
                        card(cs, regular, bold, table, halls.get(table.getHallId()), x, y);
                    }
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось собрать PDF с QR столов", e);
        }
    }

    private void card(PDPageContentStream cs, PDFont regular, PDFont bold, DiningTable table, Hall hall,
            float x, float y) throws IOException {
        float cx = x + CARD_W / 2;
        float top = y + CARD_H;
        cs.setNonStrokingColor(BRAND);
        centered(cs, bold, 16, "Food City", cx, top - 42);
        cs.setNonStrokingColor(Color.BLACK);
        centered(cs, bold, 36, table.getNumber(), cx, top - 86);
        if (hall != null) {
            centered(cs, regular, 11, hall.getNameRu() + " · " + hall.getNameKg(), cx, top - 104);
        }
        qr(cs, tableUrl(table.getQrToken()), cx - QR_SIZE / 2, top - 116 - QR_SIZE);
        centered(cs, regular, 10, HINT_RU, cx, top - 330);
        centered(cs, regular, 10, HINT_KG, cx, top - 344);
    }

    private String tableUrl(String qrToken) {
        return frontendOrigin + "/t/" + URLEncoder.encode(qrToken, StandardCharsets.UTF_8);
    }

    private static void qr(PDPageContentStream cs, String text, float x, float y) throws IOException {
        BitMatrix matrix;
        try {
            matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
        } catch (WriterException e) {
            throw new IllegalStateException("QR не построен для " + text, e);
        }
        float module = QR_SIZE / matrix.getWidth();
        for (int row = 0; row < matrix.getHeight(); row++) {
            for (int col = 0; col < matrix.getWidth(); col++) {
                if (matrix.get(col, row)) {
                    // у PDF ось Y снизу вверх, у матрицы — сверху вниз
                    cs.addRect(x + col * module, y + QR_SIZE - (row + 1) * module, module, module);
                }
            }
        }
        cs.fill();
    }

    private static void cutLines(PDPageContentStream cs) throws IOException {
        cs.setStrokingColor(Color.LIGHT_GRAY);
        cs.setLineDashPattern(new float[] {4, 4}, 0);
        cs.setLineWidth(0.5f);
        cs.moveTo(CARD_W, 0);
        cs.lineTo(CARD_W, PDRectangle.A4.getHeight());
        cs.moveTo(0, CARD_H);
        cs.lineTo(PDRectangle.A4.getWidth(), CARD_H);
        cs.stroke();
    }

    private static void centered(PDPageContentStream cs, PDFont font, float size, String text, float cx, float y)
            throws IOException {
        float width = font.getStringWidth(text) / 1000 * size;
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(cx - width / 2, y);
        cs.showText(text);
        cs.endText();
    }

    private static PDFont font(PDDocument doc, String path) throws IOException {
        try (InputStream in = QrPdfService.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Нет шрифта " + path);
            }
            return PDType0Font.load(doc, in);
        }
    }
}
