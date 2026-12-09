package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.model.CourseForms.ThemeInput;
import com.docuMind.backend.model.CourseForms.ThemeUse;
import com.docuMind.backend.model.CourseForms.ThemeView;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.repository.CourseRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.ThemeRepository;
import com.docuMind.backend.security.CurrentUser;

// The formation's themes (docs/DESIGN.md D-62), each in a branch: created the first time a trainer
// types one (for a course or a test), suggested afterwards. Tenant from CurrentUser.
@Service
public class ThemeService {

    private final ThemeRepository themeRepository;
    private final CourseRepository courseRepository;
    private final ExamRepository examRepository;
    private final CurrentUser currentUser;

    public ThemeService(ThemeRepository themeRepository, CourseRepository courseRepository, ExamRepository examRepository,
                        CurrentUser currentUser) {
        this.themeRepository = themeRepository;
        this.courseRepository = courseRepository;
        this.examRepository = examRepository;
        this.currentUser = currentUser;
    }

    // every theme, by branch then name, with how many courses and tests use it
    @Transactional(readOnly = true)
    public List<ThemeUse> list() {
        String tenantId = currentUser.tenantId();
        Map<String, int[]> uses = new HashMap<>();
        courseRepository.findByTenantIdOrderByCreatedAtDesc(tenantId)
            .forEach(c -> uses.computeIfAbsent(c.getThemeId(), k -> new int[2])[0]++);
        for (Exam e : examRepository.findByTenantIdOrderByCreatedAtDesc(tenantId))
            e.getThemeIds().forEach(id -> uses.computeIfAbsent(id, k -> new int[2])[1]++);
        return themeRepository.findByTenantIdOrderByBranchAscNameAsc(tenantId).stream().map(t -> {
            int[] u = uses.getOrDefault(t.getId(), new int[2]);
            return new ThemeUse(t.getId(), t.getBranch(), t.getName(), u[0], u[1]);
        }).toList();
    }

    // that branch's theme of this name, whatever the case, or a new one
    @Transactional
    public Theme findOrCreate(Branch branch, String rawName) {
        return findOrCreateIn(currentUser.tenantId(), branch, rawName);
    }

    // the same in a given formation: the background reading of a test, outside any request, works in
    // the exam's own formation (like its notifications)
    @Transactional
    public Theme findOrCreateIn(String tenantId, Branch branch, String rawName) {
        String name = clean(rawName);
        if (branch == null)
            throw new IllegalArgumentException("Choisissez la branche : Commun ou Spécialité.");
        if (name.isEmpty())
            throw new IllegalArgumentException("Le thème est obligatoire.");
        return themeRepository.findFirstByTenantIdAndBranchAndNameIgnoreCase(tenantId, branch, name)
            .orElseGet(() -> themeRepository.saveAndFlush(new Theme(tenantId, branch, name)));
    }

    // the names of a branch's themes in a formation, for the AI's reading to reuse
    @Transactional(readOnly = true)
    public List<String> namesIn(String tenantId, Branch branch) {
        return themeRepository.findByTenantIdOrderByBranchAscNameAsc(tenantId).stream()
            .filter(t -> t.getBranch() == branch).map(Theme::getName).toList();
    }

    // the ids of these themes, created when new; the same theme twice counts once
    @Transactional
    public List<String> findOrCreateAll(Collection<ThemeInput> inputs) {
        Set<String> ids = new LinkedHashSet<>();
        for (ThemeInput in : inputs)
            ids.add(findOrCreate(in.branch(), in.name()).getId());
        return new ArrayList<>(ids);
    }

    // these themes of the caller's formation, by branch then name (an unknown id is left out)
    @Transactional(readOnly = true)
    public List<ThemeView> views(Collection<String> ids) {
        if (ids == null || ids.isEmpty())
            return List.of();
        return themeRepository.findByIdInAndTenantId(ids, currentUser.tenantId()).stream()
            .sorted((a, b) -> a.getBranch() != b.getBranch() ? a.getBranch().compareTo(b.getBranch())
                : a.getName().compareToIgnoreCase(b.getName()))
            .map(ThemeView::of).toList();
    }

    // "  pharmacologie  clinique " -> "Pharmacologie clinique", at most 80 characters
    static String clean(String raw) {
        if (raw == null)
            return "";
        String s = raw.strip().replaceAll("\\s+", " ");
        if (s.isEmpty())
            return s;
        s = s.substring(0, 1).toUpperCase() + s.substring(1);
        return s.length() > 80 ? s.substring(0, 80).strip() : s;
    }
}
