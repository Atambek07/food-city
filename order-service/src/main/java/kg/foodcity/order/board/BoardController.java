package kg.foodcity.order.board;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Табло для ТВ в зале, без входа (SecurityConfig: {@code GET /api/board} permitAll). Обновления — {@code /topic/board}. */
@RestController
@Tag(name = "public", description = "Табло")
public class BoardController {

    private final BoardService boardService;

    public BoardController(BoardService boardService) {
        this.boardService = boardService;
    }

    @Operation(summary = "Табло: номера «Готовится» и «Готово» за рабочий день")
    @GetMapping("/api/board")
    public Board board() {
        return boardService.board();
    }
}
