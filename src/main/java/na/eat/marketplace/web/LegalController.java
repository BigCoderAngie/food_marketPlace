package na.eat.marketplace.web;

import na.eat.marketplace.service.CommissionService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** Terms of use and the privacy notice. Drafts: have them checked by a lawyer before launch. */
@Controller
public class LegalController {

    private final CommissionService commission;

    public LegalController(CommissionService commission) {
        this.commission = commission;
    }

    @GetMapping("/terms")
    public String terms(Model model) {
        model.addAttribute("rate", commission.ratePercent());
        return "legal/terms";
    }

    @GetMapping("/privacy")
    public String privacy() {
        return "legal/privacy";
    }
}
