package de.oth.swgigbackend.staff.api;

import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.staff.application.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST API for signed-in staff to maintain their own account; the id always comes from the session. */
@RestController
@RequestMapping("/account")
@PreAuthorize("isAuthenticated()")
public class AccountController {
    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PutMapping("/name")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeName(@AuthenticationPrincipal StaffUserDetails user,
                           @Valid @RequestBody AccountNameRequest request) {
        accountService.changeName(user.getId(), request.name());
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal StaffUserDetails user,
                               @Valid @RequestBody AccountPasswordRequest request) {
        accountService.changePassword(user.getId(), request.currentPassword(), request.newPassword());
    }
}
