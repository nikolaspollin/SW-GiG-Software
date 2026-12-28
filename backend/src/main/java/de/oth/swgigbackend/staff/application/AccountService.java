package de.oth.swgigbackend.staff.application;

import de.oth.swgigbackend.staff.domain.Staff;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Lets signed-in staff change their own name and password; roles and email stay with the manager. */
@Service
public class AccountService {
    private final StaffRepository staffRepository;
    private final StaffPasswords passwords;

    public AccountService(StaffRepository staffRepository, StaffPasswords passwords) {
        this.staffRepository = staffRepository;
        this.passwords = passwords;
    }

    @Transactional
    public void changeName(UUID staffId, String name) {
        requireStaff(staffId).setName(name.strip());
    }

    // The current password protects the account when someone leaves a signed-in device unattended.
    @Transactional
    public void changePassword(UUID staffId, String currentPassword, String newPassword) {
        var staff = requireStaff(staffId);
        if (!passwords.matches(currentPassword, staff.getPasswordHash()))
            throw new WrongPasswordException();
        staff.setPasswordHash(passwords.hash(newPassword));
    }

    private Staff requireStaff(UUID staffId) {
        return staffRepository.findById(staffId).orElseThrow(StaffNotFoundException::new);
    }
}
