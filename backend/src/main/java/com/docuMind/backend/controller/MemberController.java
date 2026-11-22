package com.docuMind.backend.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.LoginLinkResponse;
import com.docuMind.backend.model.AccountForms.Correction;
import com.docuMind.backend.model.AccountForms.Member;
import com.docuMind.backend.model.AccountForms.Members;
import com.docuMind.backend.model.AccountForms.NewMember;
import com.docuMind.backend.model.AccountForms.NewPassword;
import com.docuMind.backend.security.LoginLinkService.CreatedLink;
import com.docuMind.backend.services.MemberService;

import jakarta.validation.Valid;

// The members of the caller's formation (assistants and students), managed by its OWNER only
// (docs/DESIGN.md §2). Another formation's member answers 404.
@RestController
@RequestMapping("/api/v1/members")
@PreAuthorize("hasRole('OWNER')")
public class MemberController {

    private final MemberService memberService;

    // the web app's address, the same setting CORS uses (FRONT_END_URL); blank: the web app builds the link
    @Value("${app.cors.frontend-url:}")
    private String frontendUrl;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    // GET /api/v1/members: {formation, members: [Member]}
    @GetMapping
    public Members list() {
        return memberService.list();
    }

    // GET /api/v1/members/{id}
    @GetMapping("/{id}")
    public Member get(@PathVariable String id) {
        return memberService.get(id);
    }

    // POST /api/v1/members {person: {firstName, lastName, email, password}, role: STUDENT|ASSISTANT}
    // 201 the member; 409 e-mail already used; 400 another role
    @PostMapping
    public ResponseEntity<Member> create(@Valid @RequestBody NewMember form) {
        return ResponseEntity.status(HttpStatus.CREATED).body(memberService.create(form));
    }

    // PUT /api/v1/members/{id} {firstName, lastName}: the owner corrects the name
    @PutMapping("/{id}")
    public Member correct(@PathVariable String id, @Valid @RequestBody Correction form) {
        return memberService.correct(id, form);
    }

    // POST /api/v1/members/{id}/password {password}: a new password, set by the owner
    @PostMapping("/{id}/password")
    public ResponseEntity<Void> resetPassword(@PathVariable String id, @Valid @RequestBody NewPassword form) {
        memberService.resetPassword(id, form.password());
        return ResponseEntity.noContent().build();
    }

    // POST /api/v1/members/{id}/login-link: a link that signs this student in once, within 72 hours,
    // then makes them choose a password. It replaces their previous link. 400 for an assistant
    @PostMapping("/{id}/login-link")
    public ResponseEntity<LoginLinkResponse> createLoginLink(@PathVariable String id) {
        CreatedLink created = memberService.createLoginLink(id);
        String link = frontendUrl == null || frontendUrl.isBlank() ? null
            : frontendUrl.replaceAll("/+$", "") + "/t/" + created.token();
        return ResponseEntity.status(HttpStatus.CREATED).body(new LoginLinkResponse(
            created.link().getUser().getEmail(), created.token(), link, created.link().getExpiresAt()));
    }

    // DELETE /api/v1/members/{id}/login-link: the student's live link stops working
    @DeleteMapping("/{id}/login-link")
    public ResponseEntity<Void> revokeLoginLink(@PathVariable String id) {
        memberService.revokeLoginLink(id);
        return ResponseEntity.noContent().build();
    }

    // DELETE /api/v1/members/{id}: the account is deleted, with its sessions and login links
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable String id) {
        memberService.remove(id);
        return ResponseEntity.noContent().build();
    }
}
