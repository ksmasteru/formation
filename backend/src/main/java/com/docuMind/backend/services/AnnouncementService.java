package com.docuMind.backend.services;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.Announcement;
import com.docuMind.backend.model.AnnouncementForms.AnnouncementView;
import com.docuMind.backend.model.User;
import com.docuMind.backend.repository.AnnouncementRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;

// Announcements to the whole formation (docs/DESIGN.md D-63): the trainer or an assistant writes one,
// every other member is told through the bell, everyone reads them on the Annonces page. Deleting one
// takes its notifications with it. Tenant from CurrentUser; another formation's is a 404.
@Service
public class AnnouncementService {

    private final AnnouncementRepository announcementRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final CurrentUser currentUser;

    public AnnouncementService(AnnouncementRepository announcementRepository, UserRepository userRepository,
                               NotificationService notificationService, CurrentUser currentUser) {
        this.announcementRepository = announcementRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.currentUser = currentUser;
    }

    // newest first, with their author's name
    @Transactional(readOnly = true)
    public List<AnnouncementView> list() {
        List<Announcement> all = announcementRepository.findByTenantIdOrderByCreatedAtDesc(currentUser.tenantId());
        Map<String, String> names = userRepository.findAllById(all.stream().map(Announcement::getAuthorId).distinct().toList())
            .stream().collect(Collectors.toMap(User::getId, ResultsService::name));
        return all.stream().map(a -> view(a, names.get(a.getAuthorId()))).toList();
    }

    @Transactional
    public AnnouncementView post(String title, String body) {
        Announcement a = announcementRepository.save(new Announcement(currentUser.tenantId(), title.strip(), body.strip(),
            currentUser.userId()));
        notificationService.announced(a);
        return view(a, userRepository.findById(currentUser.userId()).map(ResultsService::name).orElse(null));
    }

    @Transactional
    public void delete(String id) {
        Announcement a = announcementRepository.findByIdAndTenantId(id, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Cette annonce n'existe pas."));
        announcementRepository.delete(a);
    }

    private static AnnouncementView view(Announcement a, String author) {
        return new AnnouncementView(a.getId(), a.getTitle(), a.getBody(), author, a.getCreatedAt());
    }
}
