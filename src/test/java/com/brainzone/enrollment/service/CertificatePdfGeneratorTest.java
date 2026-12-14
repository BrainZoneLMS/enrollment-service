package com.brainzone.enrollment.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.brainzone.enrollment.entity.Certificate;

class CertificatePdfGeneratorTest {

    @Test
    @DisplayName("Sinh PDF A4 Landscape 1 trang chuẩn mẫu BrainZone và giữ nguyên tiếng Việt có dấu")
    void generatePdf_RendersVietnameseSinglePageCertificate() throws Exception {
        CertificatePdfGenerator generator = new CertificatePdfGenerator();
        UUID certUuid = UUID.fromString("0cdf1fb2-48cb-4fa0-8293-8283529183ae");

        Certificate certificate = Certificate.builder()
                .certificateUuid(certUuid)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .studentName("Nguyễn Đặng Quốc Bảo")
                .courseTitle("Thiết kế hệ thống - System Design")
                .issuedAt(OffsetDateTime.of(2026, 12, 11, 8, 10, 0, 0, ZoneOffset.UTC))
                .build();

        byte[] pdfBytes = generator.generatePdf(certificate);

        assertThat(pdfBytes).isNotEmpty();
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        try (PDDocument doc = PDDocument.load(pdfBytes)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            var mediaBox = doc.getPage(0).getMediaBox();
            assertThat(mediaBox.getWidth()).isGreaterThan(mediaBox.getHeight());

            // Nếu được truyền PROPERTY debug preview path khi test thủ công, xuất PNG để kiểm tra trực quan
            String previewOut = System.getProperty("cert.preview.png");
            if (previewOut != null && !previewOut.isBlank()) {
                BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(0, 150);
                File outFile = new File(previewOut);
                if (outFile.getParentFile() != null) {
                    outFile.getParentFile().mkdirs();
                }
                ImageIO.write(img, "png", outFile);
            }

            String extractedText = new PDFTextStripper().getText(doc);
            String compactText = extractedText.replaceAll("\\s+", "");
            String normalizedUuidText = extractedText.replaceAll("[\\u2010\\u2011\\u00AD\\-]", "-");
            assertThat(compactText).contains("CERTIFICATE");
            assertThat(compactText).contains("OFACHIEVEMENT");
            assertThat(extractedText).contains("Nguyễn Đặng Quốc Bảo");
            assertThat(extractedText).contains("Thiết kế hệ thống - System Design");
            assertThat(extractedText).contains("11/12/2026");
            assertThat(normalizedUuidText).contains(certUuid.toString());
        }
    }
}
