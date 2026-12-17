package na.eat.marketplace.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import na.eat.marketplace.service.AccountService;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** After an admin reset, sends the user to choose their own password before they can do anything else. */
@Component
public class PasswordChangeInterceptor implements HandlerInterceptor {

    private final CurrentUser currentUser;
    private final AccountService accounts;

    public PasswordChangeInterceptor(CurrentUser currentUser, AccountService accounts) {
        this.currentUser = currentUser;
        this.accounts = accounts;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        var me = currentUser.details();
        if (me.isPresent() && accounts.mustChangePassword(me.get().getId())) {
            response.sendRedirect(request.getContextPath() + "/account/password");
            return false;
        }
        return true;
    }
}
