package de.oth.swgigbackend.security;

import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads staff members by email so Spring Security can verify their password and roles. */
@Service
public class StaffUserDetailsService implements UserDetailsService {
    private final StaffRepository staffRepository;

    public StaffUserDetailsService(StaffRepository staffRepository) {
        this.staffRepository = staffRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) {
        return staffRepository.findByEmail(Staff.normalizeEmail(email))
                .map(StaffUserDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown staff email"));
    }
}
