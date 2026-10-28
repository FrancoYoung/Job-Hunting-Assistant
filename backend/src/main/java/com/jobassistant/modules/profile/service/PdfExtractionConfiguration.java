package com.jobassistant.modules.profile.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** One real PDFBox extractor; explicit custom extractors may replace it for tests or future deployments. */
@Configuration(proxyBeanMethods = false)
public class PdfExtractionConfiguration {
    @Bean
    @ConditionalOnMissingBean(PdfTextExtractor.class)
    PdfTextExtractor pdfTextExtractor() { return new PdfBoxTextExtractor(); }
}
