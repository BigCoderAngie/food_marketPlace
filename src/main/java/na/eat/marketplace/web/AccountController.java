package na.eat.marketplace.web;

import na.eat.marketplace.service.AccountService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Changing your own password, and the forced change after an admin reset. */
@Controller
@RequestMapping("/account/password")
public class AccountController {

    private final AccountService accounts;
    private final CurrentUser currentUser;

    public AccountController(AccountService accounts, CurrentUser currentUser) {
        this.accounts = accounts;
        this.currentUser = currentUser;
    }

    @GetMapping
    public String form(Model model) {
        model.addAttribute("forced", accounts.mustChangePassword(currentUser.get().getId()));
        return "auth/password";
    }

    @PostMapping
    public String change(@RequestParam(required = false) String current, @RequestParam(required = false) String password,
                         @RequestParam(required = false) String repeat, RedirectAttributes flash) {
        accounts.changePassword(currentUser.get().getId(), current, password, repeat);
        flash.addFlashAttribute("ok", "Your password is changed.");
        return "redirect:" + switch (currentUser.details().orElseThrow().getRole()) {
            case ADMIN -> "/admin";
            case SELLER -> "/seller";
            case CUSTOMER -> "/";
        };
    }
}
