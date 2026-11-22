package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;

import com.docuMind.backend.model.enums.UserRole;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Request and response bodies of the formation (SUPER_ADMIN) and member (OWNER) endpoints.
public final class AccountForms {

    private AccountForms() {}

    // a new account: the name is asked in two parts; the password is the first one, changeable later
    public record Person(
        @NotBlank(message = "Le prénom est obligatoire.") @Size(max = 80, message = "Le prénom est trop long.")
        String firstName,
        @NotBlank(message = "Le nom est obligatoire.") @Size(max = 80, message = "Le nom est trop long.")
        String lastName,
        @NotBlank(message = "L'e-mail est obligatoire.") @Email(message = "Cet e-mail n'est pas valide.")
        String email,
        @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(min = 8, max = 100, message = "Le mot de passe doit faire au moins 8 caractères.")
        String password)
    {
        @Override
        public String toString() { return "Person[" + firstName + " " + lastName + ", " + email + ", password=****]"; }
    }

    // POST /api/admin/formations
    public record NewFormation(
        @NotBlank(message = "Le nom de la formation est obligatoire.") @Size(max = 120, message = "Le nom est trop long.")
        String name,
        @NotNull(message = "Le formateur est obligatoire.") @Valid
        Person owner) {}

    // one formation in the SUPER_ADMIN's list
    public record Formation(String id, String name, Instant createdAt, String ownerName, String ownerEmail,
                            long students, long assistants) {}

    // POST /api/v1/members: role is STUDENT or ASSISTANT
    public record NewMember(
        @NotBlank(message = "Le prénom est obligatoire.") @Size(max = 80, message = "Le prénom est trop long.")
        String firstName,
        @NotBlank(message = "Le nom est obligatoire.") @Size(max = 80, message = "Le nom est trop long.")
        String lastName,
        @NotBlank(message = "L'e-mail est obligatoire.") @Email(message = "Cet e-mail n'est pas valide.")
        String email,
        @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(min = 8, max = 100, message = "Le mot de passe doit faire au moins 8 caractères.")
        String password,
        @NotNull(message = "Le rôle est obligatoire.") UserRole role)
    {
        @Override
        public String toString() { return "NewMember[" + firstName + " " + lastName + ", " + email + ", " + role + ", password=****]"; }
    }

    // PUT /api/v1/members/{id}
    public record Correction(
        @NotBlank(message = "Le prénom est obligatoire.") @Size(max = 80, message = "Le prénom est trop long.")
        String firstName,
        @NotBlank(message = "Le nom est obligatoire.") @Size(max = 80, message = "Le nom est trop long.")
        String lastName) {}

    // POST /api/v1/members/{id}/password
    public record NewPassword(
        @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(min = 8, max = 100, message = "Le mot de passe doit faire au moins 8 caractères.")
        String password)
    {
        @Override
        public String toString() { return "NewPassword[password=****]"; }
    }

    // a member as the owner sees it. passwordSetBySelf: they chose their password (false: the owner
    // or the admin set it)
    public record Member(String id, String name, String firstName, String lastName, String email, UserRole role,
                         Boolean passwordSetBySelf, Instant passwordSetAt)
    {
        public static Member of(User user) {
            return new Member(user.getId(), user.getName(), user.getFirstName(), user.getLastName(), user.getEmail(),
                user.getRole(), user.getPasswordSetBy() == null ? null : user.getPasswordSetBy().equals(user.getEmail()),
                user.getPasswordSetAt());
        }
    }

    // GET /api/v1/members: the formation's name and its assistants and students, by name
    public record Members(String formation, List<Member> members) {}
}
