package na.eat.marketplace.web.admin;

import na.eat.marketplace.domain.CommissionStatement;
import na.eat.marketplace.domain.OrderStatus;
import na.eat.marketplace.domain.StatementStatus;
import na.eat.marketplace.repo.AuditLogRepository;
import na.eat.marketplace.repo.NotificationRepository;
import na.eat.marketplace.repo.OrderRepository;
import na.eat.marketplace.repo.UserRepository;
import na.eat.marketplace.service.*;
import na.eat.marketplace.web.CurrentUser;
import na.eat.marketplace.web.PrivateFiles;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Stream;

/** Admin website (SRS 7.3, section 13). */
@Controller
@RequestMapping("/admin")
public class AdminController {

    private final SellerService sellers;
    private final OrderService orders;
    private final ReviewService reviews;
    private final MenuService menus;
    private final ReportService reports;
    private final OrderRepository orderRepo;
    private final UserRepository users;
    private final AuditLogRepository auditLogs;
    private final NotificationRepository notificationRepo;
    private final CommissionService commission;
    private final VerificationService verification;
    private final AccountService accounts;
    private final CurrentUser currentUser;

    public AdminController(SellerService sellers, OrderService orders, ReviewService reviews, MenuService menus,
                           ReportService reports, OrderRepository orderRepo, UserRepository users,
                           AuditLogRepository auditLogs, NotificationRepository notificationRepo,
                           CommissionService commission, VerificationService verification, AccountService accounts,
                           CurrentUser currentUser) {
        this.verification = verification;
        this.accounts = accounts;
        this.sellers = sellers;
        this.orders = orders;
        this.reviews = reviews;
        this.menus = menus;
        this.reports = reports;
        this.orderRepo = orderRepo;
        this.users = users;
        this.auditLogs = auditLogs;
        this.notificationRepo = notificationRepo;
        this.commission = commission;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public String dashboard(Model model) {
        model.addAttribute("stats", reports.platform());
        model.addAttribute("pending", sellers.pendingVerification());
        model.addAttribute("problems", orderRepo.findByStatusOrderByPlacedAtAsc(OrderStatus.DELIVERY_PROBLEM));
        model.addAttribute("statuses", OrderStatus.values());
        return "admin/dashboard";
    }

    @GetMapping("/sellers")
    @Transactional(readOnly = true)
    public String sellers(Model model) {
        model.addAttribute("sellers", sellers.all());
        return "admin/sellers";
    }

    /** The review screen: the seller's details, their documents and the verification checklist. */
    @GetMapping("/sellers/{id}")
    @Transactional(readOnly = true)
    public String reviewSeller(@PathVariable Long id, Model model) {
        var s = sellers.get(id);
        model.addAttribute("s", s);
        model.addAttribute("documents", verification.documents(s));
        model.addAttribute("today", verification.today());
        return "admin/seller-review";
    }

    @GetMapping("/sellers/{id}/documents/{docId}")
    @Transactional(readOnly = true)
    public ResponseEntity<Resource> sellerDocument(@PathVariable Long id, @PathVariable Long docId) {
        return PrivateFiles.send(verification.openForAdmin(id, docId));
    }

    @PostMapping("/sellers/{id}/verify")
    public String verifySeller(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean idMatches,
                               @RequestParam(defaultValue = "false") boolean phoneConfirmed,
                               @RequestParam(defaultValue = "false") boolean kitchenOk,
                               @RequestParam(required = false) LocalDate certificateExpires, RedirectAttributes flash) {
        verification.verify(id, new VerificationService.Checklist(idMatches, phoneConfirmed, kitchenOk, certificateExpires),
                currentUser.label());
        flash.addFlashAttribute("ok", "Seller verified. Their shop is now live.");
        return "redirect:/admin/sellers/" + id;
    }

    @PostMapping("/sellers/{id}/certificate")
    public String sellerCertificate(@PathVariable Long id, @RequestParam(required = false) LocalDate expires,
                                    @RequestParam(defaultValue = "false") boolean clear, RedirectAttributes flash) {
        if (clear) {
            verification.clearCertificate(id, currentUser.label());
            flash.addFlashAttribute("ok", "Health certificate badge removed.");
        } else {
            verification.confirmCertificate(id, expires, currentUser.label());
            flash.addFlashAttribute("ok", "Health certificate checked. Customers now see the badge.");
        }
        return "redirect:/admin/sellers/" + id;
    }

    @PostMapping("/sellers/{id}/{action}")
    public String sellerAction(@PathVariable Long id, @PathVariable String action,
                               @RequestParam(required = false) String reason, RedirectAttributes flash) {
        String actor = currentUser.label();
        switch (action) {
            case "reject" -> sellers.reject(id, reason, actor);
            case "suspend" -> sellers.suspend(id, reason, actor);
            case "reinstate" -> sellers.reinstate(id, actor);
            default -> throw new BusinessException("Unknown action.");
        }
        flash.addFlashAttribute("ok", "Seller updated.");
        return "redirect:/admin/sellers/" + id;
    }

    @GetMapping("/fees")
    @Transactional(readOnly = true)
    public String fees(Model model) {
        List<CommissionStatement> all = commission.all();
        LocalDate today = commission.today();
        model.addAttribute("statements", all);
        model.addAttribute("today", today);
        model.addAttribute("rate", commission.ratePercent());
        model.addAttribute("outstanding", total(all.stream().filter(s -> s.getStatus() == StatementStatus.DUE)));
        model.addAttribute("overdue", total(all.stream().filter(s -> s.isOverdue(today))));
        model.addAttribute("collected", total(all.stream().filter(s -> s.getStatus() == StatementStatus.PAID)));
        model.addAttribute("lastMonth", YearMonth.from(today).minusMonths(1));
        return "admin/fees";
    }

    @PostMapping("/fees/issue")
    public String issueFees(RedirectAttributes flash) {
        int n = commission.issue(YearMonth.from(commission.today()).minusMonths(1));
        flash.addFlashAttribute("ok", n == 0 ? "No new statements: last month is already billed or had no completed orders."
                : n + " statement" + (n == 1 ? "" : "s") + " issued.");
        return "redirect:/admin/fees";
    }

    @PostMapping("/fees/{id}/{action}")
    public String feeAction(@PathVariable Long id, @PathVariable String action,
                            @RequestParam(required = false) String note, RedirectAttributes flash) {
        String actor = currentUser.label();
        String done = switch (action) {
            case "paid" -> { commission.markPaid(id, note, actor); yield "Marked as paid."; }
            case "waive" -> { commission.waive(id, note, actor); yield "Fees waived."; }
            case "hold" -> { commission.hold(id, actor); yield "Shop put on hold until the fees are paid."; }
            case "release" -> { commission.releaseHold(id, actor); yield "Hold lifted."; }
            default -> throw new BusinessException("Unknown action.");
        };
        flash.addFlashAttribute("ok", done);
        return "redirect:/admin/fees";
    }

    private static BigDecimal total(Stream<CommissionStatement> s) {
        return s.map(CommissionStatement::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @GetMapping("/orders")
    @Transactional(readOnly = true)
    public String orders(Model model) {
        model.addAttribute("orders", orderRepo.findTop50ByOrderByPlacedAtDesc());
        return "admin/orders";
    }

    @GetMapping("/orders/{code}")
    @Transactional(readOnly = true)
    public String order(@PathVariable String code, Model model) {
        model.addAttribute("order", orders.byCode(code));
        return "admin/order";
    }

    @PostMapping("/orders/{code}/resolve")
    public String resolve(@PathVariable String code, @RequestParam OrderStatus outcome,
                          @RequestParam(required = false) String note, RedirectAttributes flash) {
        orders.adminResolve(code, outcome, note, currentUser.label());
        flash.addFlashAttribute("ok", "Order resolved.");
        return "redirect:/admin/orders/" + code;
    }

    @GetMapping("/reviews")
    @Transactional(readOnly = true)
    public String reviews(Model model) {
        model.addAttribute("reviews", reviews.all());
        return "admin/reviews";
    }

    @PostMapping("/reviews/{id}")
    public String moderate(@PathVariable Long id, @RequestParam boolean hidden, RedirectAttributes flash) {
        reviews.setHidden(id, hidden, currentUser.label());
        flash.addFlashAttribute("ok", hidden ? "Review hidden." : "Review visible again.");
        return "redirect:/admin/reviews";
    }

    @GetMapping("/categories")
    public String categories(Model model) {
        model.addAttribute("categories", menus.allCategories());
        return "admin/categories";
    }

    @PostMapping("/categories")
    public String addCategory(@RequestParam String name, @RequestParam(required = false) String icon, RedirectAttributes flash) {
        menus.addCategory(name, icon, currentUser.label());
        flash.addFlashAttribute("ok", "Category added.");
        return "redirect:/admin/categories";
    }

    @PostMapping("/categories/{id}/toggle")
    public String toggleCategory(@PathVariable Long id) {
        menus.toggleCategory(id, currentUser.label());
        return "redirect:/admin/categories";
    }

    @GetMapping("/users")
    public String users(Model model) {
        model.addAttribute("users", users.findAllByOrderByCreatedAtDesc());
        return "admin/users";
    }

    /** For someone who forgot their password. The temporary password is shown once, to pass on by phone. */
    @PostMapping("/users/{id}/reset-password")
    public String resetPassword(@PathVariable Long id, RedirectAttributes flash) {
        var user = users.findById(id).orElseThrow(() -> new NotFoundException("User not found"));
        String temp = accounts.resetPassword(id, currentUser.details().orElseThrow().getId(), currentUser.label());
        flash.addFlashAttribute("ok", "Temporary password for " + user.getName() + " (" + user.getContact() + "): " + temp
                + ". Give it to them by phone, not by email or chat. They must choose their own password when they log in.");
        return "redirect:/admin/users";
    }

    @GetMapping("/audit")
    public String audit(Model model) {
        model.addAttribute("logs", auditLogs.findTop100ByOrderByAtDesc());
        model.addAttribute("notifications", notificationRepo.findTop100ByOrderByCreatedAtDesc());
        return "admin/audit";
    }
}
