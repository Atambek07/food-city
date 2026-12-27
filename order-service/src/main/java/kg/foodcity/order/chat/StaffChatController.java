package kg.foodcity.order.chat;

import java.util.List;
import kg.foodcity.order.shift.ShiftService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/staff/chat")
public class StaffChatController {
    private final StaffChatService chat;

    public StaffChatController(StaffChatService chat) {
        this.chat = chat;
    }

    @GetMapping
    public List<StaffChatService.Message> history(@AuthenticationPrincipal Jwt user,
            @RequestParam(required = false) Long with) {
        return chat.history(ShiftService.userId(user), with);
    }

    @GetMapping("/contacts")
    public List<StaffChatService.Contact> contacts(@AuthenticationPrincipal Jwt user) {
        return chat.contacts(ShiftService.userId(user));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StaffChatService.Message send(@AuthenticationPrincipal Jwt user, @RequestBody StaffChatService.Send body) {
        return chat.send(ShiftService.userId(user), user.getClaimAsString("name"), body);
    }
}
