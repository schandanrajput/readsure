package com.readsure.config;

import com.readsure.eval.SampleData;
import com.readsure.service.DocumentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Loads a few fake invoices at startup so a visitor sees a working queue immediately. */
@Component
public class SeedRunner implements ApplicationRunner {

    private final DocumentService documents;
    private final boolean seed;

    public SeedRunner(DocumentService documents, @Value("${readsure.seed-samples}") boolean seed) {
        this.documents = documents;
        this.seed = seed;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!seed) return;
        for (SampleData.SampleDoc s : SampleData.generate(8, 42, 4)) {
            documents.ingestText(s.filename(), s.text(), "sample-loader");
        }
    }
}
