package com.docuMind.backend.services;

import java.util.EnumSet;
import java.util.Set;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.InvalidRoleException;
import com.docuMind.backend.exception.UserNotFoundException;
import com.docuMind.backend.model.AccountForms.Correction;
import com.docuMind.backend.model.AccountForms.Member;
import com.docuMind.backend.model.AccountForms.Members;
import com.docuMind.backend.model.AccountForms.NewMember;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.security.RefreshTokenRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;
import com.docuMind.backend.security.LoginLinkRepository;
import com.docuMind.backend.security.LoginLinkService;
import com.docuMind.backend.security.LoginLinkService.CreatedLink;

// The members of the caller's formation, managed by its OWNER (MemberController): the assistants
// and the students. Every lookup is scoped by CurrentUser.tenantId(): a member of another
// formation answers 404, like one that doesn't exist.
@Service
public class MemberService {

    // the roles an owner gives; the owner itself is not one of the members
    static final Set<UserRole> MEMBER_ROLES = EnumSet.of(UserRole.ASSISTANT, UserRole.STUDENT);

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final LoginLinkRepository loginLinkRepository;
    private final UserService userService;
    private final LoginLinkService loginLinkService;
    private final SubmissionRepository submissionRepository;
    private final CurrentUser currentUser;

    public MemberService(UserRepository userRepository, TenantRepository tenantRepository,
                         RefreshTokenRepository refreshTokenRepository, LoginLinkRepository loginLinkRepository,
                         UserService userService, LoginLinkService loginLinkService,
                         SubmissionRepository submissionRepository, CurrentUser currentUser) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.loginLinkRepository = loginLinkRepository;
        this.userService = userService;
        this.loginLinkService = loginLinkService;
        this.submissionRepository = submissionRepository;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public Members list() {
        String tenantId = currentUser.tenantId();
        String formation = tenantRepository.findById(tenantId).map(t -> t.getName()).orElse(null);
        return new Members(formation, userRepository.findByTenantIdAndRoleInOrderByNameAsc(tenantId, MEMBER_ROLES)
            .stream().map(Member::of).toList());
    }

    @Transactional(readOnly = true)
    public Member get(String id) {
        return Member.of(member(id));
    }

    // A new assistant account in the formation; 409 when the e-mail is taken. Students are created by
    // the SUPER_ADMIN, who assigns them to a formation (FormationService.addStudent, DESIGN D-54)
    @Transactional
    public Member create(NewMember form) {
        if (form.role() == UserRole.STUDENT)
            throw new AccessDeniedException("Les comptes étudiants sont créés par l'administrateur de la plateforme.");
        if (!MEMBER_ROLES.contains(form.role()))
            throw new InvalidRoleException("Un membre est un assistant ou un étudiant.");
        return Member.of(userService.createAccount(form.firstName(), form.lastName(), form.email(), form.password(),
            form.role(), currentUser.tenantId(), currentUser.email()));
    }

    @Transactional
    public Member correct(String id, Correction form) {
        User member = member(id);
        member.setNames(form.firstName().strip(), form.lastName().strip());
        return Member.of(userRepository.save(member));
    }

    // a new password (they forgot theirs), recorded as set by the owner
    @Transactional
    public void resetPassword(String id, String password) {
        userService.setPassword(member(id), password, currentUser.email());
    }

    // the account is deleted, with its sessions and its login links. Refused (409) for a student who
    // has taken a test: what happens to their results is decided later (EXAM_PLAN.md E-2)
    @Transactional
    public void remove(String id) {
        User member = member(id);
        if (submissionRepository.existsByStudentId(member.getId()))
            throw new ConflictException("Ce membre a déjà rendu un test : son compte ne peut pas être supprimé pour l'instant.");
        refreshTokenRepository.deleteByUser(member);
        loginLinkRepository.deleteByUser(member);
        userRepository.delete(member);
    }

    // a login link for a student of the formation; it replaces the student's previous one
    @Transactional
    public CreatedLink createLoginLink(String id) {
        return loginLinkService.create(member(id), currentUser.email());
    }

    // the student's live login link stops working
    @Transactional
    public void revokeLoginLink(String id) {
        loginLinkService.revoke(member(id));
    }

    // an assistant or a student of the caller's formation; 404 otherwise
    User member(String id) {
        return userRepository.findByIdAndTenantId(id, currentUser.tenantId())
            .filter(user -> MEMBER_ROLES.contains(user.getRole()))
            .orElseThrow(() -> new UserNotFoundException("Ce membre n'existe pas."));
    }
}
