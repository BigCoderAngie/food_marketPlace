package na.eat.marketplace.web.seller;

import na.eat.marketplace.domain.DocumentKind;
import na.eat.marketplace.domain.Seller;
import na.eat.marketplace.service.VerificationService;
import na.eat.marketplace.web.PrivateFiles;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** The seller's side of verification: what they've sent, and adding or fixing documents. */
@Controller
@RequestMapping("/seller/verification")
public class SellerVerificationController {

    private final SellerSupport support;
    private final VerificationService verification;

    public SellerVerificationController(SellerSupport support, VerificationService verification) {
        this.support = support;
        this.verification = verification;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public String page(Model model) {
        Seller s = support.seller();
        model.addAttribute("seller", s);
        model.addAttribute("documents", verification.documents(s));
        model.addAttribute("kinds", DocumentKind.values());
        model.addAttribute("today", verification.today());
        return "seller/verification";
    }

    @PostMapping("/upload")
    public String upload(@RequestParam(required = false) DocumentKind kind, @RequestParam(required = false) MultipartFile file,
                         RedirectAttributes flash) {
        verification.upload(support.seller(), kind, file, support.actor());
        flash.addFlashAttribute("ok", "Uploaded. Only Eat.na admins can see your documents.");
        return "redirect:/seller/verification";
    }

    @PostMapping("/{id}/remove")
    public String remove(@PathVariable Long id, RedirectAttributes flash) {
        verification.remove(support.seller(), id, support.actor());
        flash.addFlashAttribute("ok", "Removed.");
        return "redirect:/seller/verification";
    }

    @PostMapping("/resubmit")
    public String resubmit(RedirectAttributes flash) {
        verification.resubmit(support.seller(), support.actor());
        flash.addFlashAttribute("ok", "Sent. We'll review your shop again.");
        return "redirect:/seller/verification";
    }

    @GetMapping("/{id}/file")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> file(@PathVariable Long id) {
        return PrivateFiles.send(verification.openForSeller(support.seller(), id));
    }
}
