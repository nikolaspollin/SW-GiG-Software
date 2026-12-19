package de.oth.swgigbackend.security;

import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Reloads the signed-in staff member on every request, so deactivation and role changes apply immediately. */
public class ActiveStaffFilter extends OncePerRequestFilter {
    private final StaffRepository staffRepository;

    public ActiveStaffFilter(StaffRepository staffRepository) {
        this.staffRepository = staffRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        // Only real session logins carry StaffUserDetails; anonymous requests and test users are left alone.
        if (authentication == null || !(authentication.getPrincipal() instanceof StaffUserDetails signedIn)) {
            chain.doFilter(request, response);
            return;
        }

        var staff = staffRepository.findById(signedIn.getId()).filter(Staff::isActive);
        if (staff.isEmpty()) {
            // A deactivated account loses its session at once instead of keeping it until the timeout.
            var session = request.getSession(false);
            if (session != null) session.invalidate();
            SecurityContextHolder.clearContext();
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            return;
        }

        // A new context keeps the one stored in the session untouched; the next request simply reloads again.
        var current = new StaffUserDetails(staff.get());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(current, null, current.getAuthorities()));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}
