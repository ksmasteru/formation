package com.docuMind.backend.services;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.docuMind.backend.model.PlatformQuestion;
import com.docuMind.backend.repository.PlatformQuestionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

// The platform's bank is filled from the JSON files under resources/platform-bank/ (docs/DESIGN.md
// D-66), once the application is up: a question not there yet is added, one already there (same
// wording) is left as it is, except its answer when the file gives one. So it runs at every start
// at no cost, and adding a file, or answers to a file, then restarting is how the bank grows.
// Outside any request: no tenant (the bank is global). A file that can't be read is logged, never
// stops the application.
@Component
public class PlatformBankImport {

    private static final Logger log = LoggerFactory.getLogger(PlatformBankImport.class);

    public record Result(int added, int answersUpdated, int duplicates, int unchanged, List<String> skipped) {}

    private final PlatformQuestionRepository repository;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final boolean onStartup;
    private final String location;

    public PlatformBankImport(PlatformQuestionRepository repository, TransactionTemplate tx, ObjectMapper mapper,
                              @Value("${app.platform-bank.import-on-startup:true}") boolean onStartup,
                              @Value("${app.platform-bank.location:classpath*:platform-bank/*.json}") String location) {
        this.repository = repository;
        this.tx = tx;
        this.mapper = mapper;
        this.onStartup = onStartup;
        this.location = location;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void importBundled() {
        if (!onStartup)
            return;
        Resource[] files;
        try {
            files = new PathMatchingResourcePatternResolver().getResources(location);
        } catch (IOException e) {
            log.warn("Banque de la plateforme : fichiers introuvables ({}) : {}", location, e.getMessage());
            return;
        }
        for (Resource file : files) {
            try (InputStream in = file.getInputStream()) {
                Result r = importJson(in.readAllBytes());
                log.info("Banque de la plateforme, {} : {} ajoutées, {} réponses mises à jour, {} déjà là, {} en double, {} ignorées",
                    file.getFilename(), r.added(), r.answersUpdated(), r.unchanged(), r.duplicates(), r.skipped().size());
                r.skipped().stream().limit(20).forEach(s -> log.warn("Banque de la plateforme, {} : {}", file.getFilename(), s));
            } catch (Exception e) {
                log.error("Banque de la plateforme : {} n'a pas pu être importé : {}", file.getFilename(), e.getMessage());
            }
        }
    }

    public Result importJson(byte[] json) throws IOException {
        PlatformBankFile.Parsed parsed = PlatformBankFile.parse(json, mapper);
        return tx.execute(status -> {
            Map<String, Object[]> there = new HashMap<>();   // wording -> [id, wording, correct]
            repository.findWordings().forEach(row -> there.put((String) row[1], row));
            List<PlatformQuestion> added = new ArrayList<>();
            int updated = 0, unchanged = 0;
            for (PlatformBankFile.Row row : parsed.rows()) {
                Object[] existing = there.get(row.wording());
                if (existing == null) {
                    added.add(new PlatformQuestion(row.branch(), row.source(), row.stem(), row.options(), row.correct(), row.wording()));
                } else if (row.correct() != null && !Objects.equals(row.correct(), existing[2])) {
                    PlatformQuestion q = repository.findById((String) existing[0]).orElseThrow();
                    q.setCorrectOptions(row.correct());
                    updated++;
                } else {
                    unchanged++;
                }
            }
            repository.saveAll(added);
            return new Result(added.size(), updated, parsed.duplicates(), unchanged, parsed.skipped());
        });
    }
}
