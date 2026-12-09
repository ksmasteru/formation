package com.docuMind.backend.services;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.Announcement;
import com.docuMind.backend.model.Course;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.Notification;
import com.docuMind.backend.model.NotificationForms.NotificationList;
import com.docuMind.backend.model.NotificationForms.NotificationView;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.enums.NotificationType;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.NotificationRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;

// In-app notifications (docs/DESIGN.md D-60). The events write them in their own transaction (a
// notification exists only if what it tells happened); the recipients are found within the event's
// formation, which comes from an exam already loaded within the caller's tenant (like a submission's
// tenant_id, §5.1). Reading them is the caller's own: CurrentUser's user and tenant. French texts.
@Service
public class NotificationService {

    static final Set<UserRole> STAFF = Set.of(UserRole.OWNER, UserRole.ASSISTANT);
    static final Set<UserRole> STUDENTS = Set.of(UserRole.STUDENT);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;

    public NotificationService(NotificationRepository notificationRepository, UserRepository userRepository,
                               CurrentUser currentUser) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.currentUser = currentUser;
    }

    // ---- the events ----

    // a test is published: every student of the formation has a new test to take
    public void examPublished(Exam exam, int questions) {
        for (String student : members(exam.getTenantId(), STUDENTS))
            add(exam.getTenantId(), student, exam.getId(), NotificationType.EXAM_PUBLISHED,
                "Nouveau test : " + exam.getTitle(),
                questions + " question" + (questions > 1 ? "s" : "") + ". Répondez, puis envoyez vos réponses à la fin.",
                "/examens/" + exam.getId());
    }

    // A student sent their copy: one notification per test for each staff member, growing with the
    // copies sent until they open it ("12 copies envoyées")
    public void copySent(Exam exam, String studentId) {
        String student = userRepository.findById(studentId).map(ResultsService::name).orElse("Un étudiant");
        for (String staff : members(exam.getTenantId(), STAFF))
            grouped(exam.getTenantId(), staff, exam.getId(), NotificationType.COPIES_SENT, "copies:" + exam.getId(),
                n -> n == 1 ? student + " a envoyé sa copie" : n + " copies envoyées",
                n -> exam.getTitle(),
                n -> n == 1 ? "/resultats/" + exam.getId() + "/" + studentId : "/resultats/" + exam.getId());
    }

    // the key was published: each copy sent before it is graded now
    public void copiesGraded(Exam exam, Collection<Submission> graded) {
        for (Submission s : graded)
            add(exam.getTenantId(), s.getStudentId(), exam.getId(), NotificationType.COPY_GRADED,
                "Copie corrigée : " + exam.getTitle(), "Votre note : " + score(s.getScore(), s.getTotal()) + ".",
                "/examens/" + exam.getId() + "/rapport");
    }

    public record ScoreChange(Submission submission, int oldScore, int oldTotal) {}

    // a key fix changed official scores (rule 7); practice attempts are the student's own and say nothing
    public void scoresChanged(Exam exam, Collection<ScoreChange> changes) {
        for (ScoreChange c : changes) {
            Submission s = c.submission();
            add(exam.getTenantId(), s.getStudentId(), exam.getId(), NotificationType.SCORE_CHANGED,
                "Note modifiée : " + exam.getTitle(),
                "Le corrigé a été modifié : votre note passe de " + score(c.oldScore(), c.oldTotal()) + " à "
                    + score(s.getScore(), s.getTotal()) + ".",
                "/examens/" + exam.getId() + "/rapport");
        }
    }

    // the AI finished reading a test (a minute or so): its uploader can check it
    public void readingDone(Exam exam, int questions, int warnings) {
        add(exam.getTenantId(), exam.getCreatedBy(), exam.getId(), NotificationType.READING_DONE,
            "Test lu : " + exam.getTitle(),
            questions + " question" + (questions > 1 ? "s" : "") + " à vérifier avant de publier"
                + (warnings > 0 ? ", " + warnings + " point" + (warnings > 1 ? "s" : "") + " signalé" + (warnings > 1 ? "s" : "") : "") + ".",
            "/tests/" + exam.getId());
    }

    public void readingFailed(Exam exam, String error) {
        add(exam.getTenantId(), exam.getCreatedBy(), exam.getId(), NotificationType.READING_FAILED,
            "Lecture échouée : " + exam.getTitle(), error, "/tests/" + exam.getId());
    }

    // a new course in the "Cours" tab: every student of the formation
    public void courseAdded(Course course, Theme theme) {
        String branch = theme.getBranch() == Branch.COMMUN ? "Commun" : "Spécialité";
        for (String student : members(course.getTenantId(), STUDENTS))
            add(course.getTenantId(), student, null, NotificationType.COURSE_ADDED, "Nouveau cours : " + course.getTitle(),
                branch + " · " + theme.getName() + ". À télécharger dans l'onglet Cours.", "/cours");
    }

    // an announcement: every member of the formation but its author, staff included
    public void announced(Announcement a) {
        String preview = a.getBody().strip().replaceAll("\\s+", " ");
        if (preview.length() > 200)
            preview = preview.substring(0, 199) + "…";
        for (User member : userRepository.findByTenantIdAndRoleInOrderByNameAsc(a.getTenantId(),
                Set.of(UserRole.OWNER, UserRole.ASSISTANT, UserRole.STUDENT))) {
            if (member.getId().equals(a.getAuthorId()))
                continue;
            Notification n = new Notification(a.getTenantId(), member.getId(), null, NotificationType.ANNOUNCEMENT, null);
            n.setAnnouncementId(a.getId());
            n.update("Annonce : " + a.getTitle(), preview, "/annonces");
            notificationRepository.save(n);
        }
    }

    // ---- the caller's own ----

    @Transactional(readOnly = true)
    public NotificationList list() {
        String userId = currentUser.userId(), tenantId = currentUser.tenantId();
        List<NotificationView> items = notificationRepository.findTop50ByUserIdAndTenantIdOrderByCreatedAtDesc(userId, tenantId)
            .stream().map(NotificationView::of).toList();
        return new NotificationList(notificationRepository.countByUserIdAndTenantIdAndReadAtIsNull(userId, tenantId), items);
    }

    @Transactional(readOnly = true)
    public long unread() {
        return notificationRepository.countByUserIdAndTenantIdAndReadAtIsNull(currentUser.userId(), currentUser.tenantId());
    }

    // another user's notification is a 404, like another formation's row
    @Transactional
    public void markRead(String id) {
        notificationRepository.findByIdAndUserIdAndTenantId(id, currentUser.userId(), currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Cette notification n'existe pas."))
            .markRead();
    }

    @Transactional
    public int markAllRead() {
        return notificationRepository.markAllRead(currentUser.userId(), currentUser.tenantId(), Instant.now());
    }

    // ---- helpers ----

    private List<String> members(String tenantId, Set<UserRole> roles) {
        return userRepository.findByTenantIdAndRoleInOrderByNameAsc(tenantId, roles).stream().map(User::getId).toList();
    }

    private void add(String tenantId, String userId, String examId, NotificationType type, String title, String body, String link) {
        Notification n = new Notification(tenantId, userId, examId, type, null);
        n.update(title, body, link);
        notificationRepository.save(n);
    }

    private void grouped(String tenantId, String userId, String examId, NotificationType type, String groupKey,
                         IntFunction<String> title, IntFunction<String> body, IntFunction<String> link) {
        Notification n = notificationRepository.findFirstByUserIdAndGroupKeyAndReadAtIsNull(userId, groupKey)
            .orElseGet(() -> new Notification(tenantId, userId, examId, type, groupKey));
        int count = n.getItemCount() + 1;
        n.update(title.apply(count), body.apply(count), link.apply(count));
        notificationRepository.save(n);
    }

    // "6/9 (67 %)", or a dash when every question was cancelled (D-20)
    static String score(Integer score, Integer total) {
        if (score == null || total == null || total == 0)
            return "—";
        return score + "/" + total + " (" + Math.round(100.0 * score / total) + " %)";
    }
}
