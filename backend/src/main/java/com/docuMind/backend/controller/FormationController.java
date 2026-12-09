package com.docuMind.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.AccountForms.Formation;
import com.docuMind.backend.model.AccountForms.Member;
import com.docuMind.backend.model.AccountForms.NewFormation;
import com.docuMind.backend.model.AccountForms.Person;
import com.docuMind.backend.services.FormationService;

import jakarta.validation.Valid;

// The platform owner's endpoints: the formations and their owners. /api/admin/** is also limited to
// SUPER_ADMIN in SecurityConfig.
@RestController
@RequestMapping("/api/admin/formations")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class FormationController {

    private final FormationService formationService;

    public FormationController(FormationService formationService) {
        this.formationService = formationService;
    }

    // GET /api/admin/formations: every formation, newest first, with its owner and member counts
    @GetMapping
    public List<Formation> list() {
        return formationService.list();
    }

    // POST /api/admin/formations {name, owner: {firstName, lastName, email, password}}
    // 201 the formation; 409 when the owner's e-mail is already used
    @PostMapping
    public ResponseEntity<Formation> create(@Valid @RequestBody NewFormation form) {
        return ResponseEntity.status(HttpStatus.CREATED).body(formationService.create(form));
    }

    // POST /api/admin/formations/{id}/students {firstName, lastName, email, password}: a student of
    // that formation (its owner's), DESIGN D-54. 201 the member; 404 unknown formation; 409 e-mail used
    @PostMapping("/{id}/students")
    public ResponseEntity<Member> addStudent(@PathVariable String id, @Valid @RequestBody Person student) {
        return ResponseEntity.status(HttpStatus.CREATED).body(formationService.addStudent(id, student));
    }
}
