package com.jobassistant.modules.aitools;

import java.lang.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;

/** Real A login/CSRF/repositories in H2; no production identity bypass. */
@Target(ElementType.TYPE) @Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:aitools_sync;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration/account",
    "account.deletion.worker-enabled=false", "aitools.deepseek.api-key=",
    "photo.storage-directory=target/ai-tools-sync-photos",
    "account.auth.max-attempts-per-minute=10000", "account.auth.max-attempts-per-identity=10000"
})
@AutoConfigureMockMvc @ActiveProfiles("account-test")
public @interface AiToolsHttpTest { }
