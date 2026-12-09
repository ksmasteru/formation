package com.docuMind.backend.services;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AccountForms.Formation;
import com.docuMind.backend.model.AccountForms.Member;
import com.docuMind.backend.model.AccountForms.NewFormation;
import com.docuMind.backend.model.AccountForms.Person;
import com.docuMind.backend.model.Tenant;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;

// The formations (tenants), managed by the SUPER_ADMIN: each one is created with its owner (the
// trainer), who then creates the formation's assistants (MemberService). Students are created here,
// by the SUPER_ADMIN, each one assigned to a formation, so to its owner (DESIGN D-54). The formation
// comes from the request: the SUPER_ADMIN works across formations and has no tenant of its own.
@Service
public class FormationService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final UserService userService;
    private final CurrentUser currentUser;

    public FormationService(TenantRepository tenantRepository, UserRepository userRepository,
                            UserService userService, CurrentUser currentUser) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.userService = userService;
        this.currentUser = currentUser;
    }

    // a formation and its owner's account; 409 when the owner's e-mail is already used
    @Transactional
    public Formation create(NewFormation form) {
        Tenant tenant = tenantRepository.save(new Tenant(form.name().strip()));
        Person owner = form.owner();
        User account = userService.createAccount(owner.firstName(), owner.lastName(), owner.email(),
            owner.password(), UserRole.OWNER, tenant.getId(), currentUser.email());
        return new Formation(tenant.getId(), tenant.getName(), tenant.getCreatedAt(), account.getName(),
            account.getEmail(), 0, 0);
    }

    // a student account in that formation; 404 for an unknown formation, 409 when the e-mail is taken
    @Transactional
    public Member addStudent(String formationId, Person student) {
        Tenant tenant = tenantRepository.findById(formationId)
            .orElseThrow(() -> new NotFoundException("Cette formation n'existe pas."));
        return Member.of(userService.createAccount(student.firstName(), student.lastName(), student.email(),
            student.password(), UserRole.STUDENT, tenant.getId(), currentUser.email()));
    }

    @Transactional(readOnly = true)
    public List<Formation> list() {
        return tenantRepository.findAllByOrderByCreatedAtDesc().stream().map(tenant -> {
            User owner = userRepository.findFirstByTenantIdAndRole(tenant.getId(), UserRole.OWNER).orElse(null);
            return new Formation(tenant.getId(), tenant.getName(), tenant.getCreatedAt(),
                owner == null ? null : owner.getName(), owner == null ? null : owner.getEmail(),
                userRepository.countByTenantIdAndRole(tenant.getId(), UserRole.STUDENT),
                userRepository.countByTenantIdAndRole(tenant.getId(), UserRole.ASSISTANT));
        }).toList();
    }
}
