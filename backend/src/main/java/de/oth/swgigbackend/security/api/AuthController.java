package de.oth.swgigbackend.security.api;

import de.oth.swgigbackend.security.StaffUserDetails;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells the frontend who is signed in. Login and logout are handled by the security filter chain. */
@RestController
@RequestMapping("/auth")
@PreAuthorize("isAuthenticated()")
public class AuthController {
    @GetMapping("/me")
    public CurrentStaffResponse me(@AuthenticationPrincipal StaffUserDetails user) {
        return CurrentStaffResponse.from(user);
    }
}
