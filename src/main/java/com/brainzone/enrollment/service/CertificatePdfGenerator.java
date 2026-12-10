package com.brainzone.enrollment.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.brainzone.enrollment.entity.Certificate;

/**
 * Sinh tệp PDF 1.4 chuẩn (A4 Landscape 842x595pt) cho Giấy chứng nhận tốt nghiệp BrainZone LMS.
 * Thuần Java không phụ thuộc thư viện nặng bên ngoài, tương thích mọi trình xem PDF (Chrome, Edge, Adobe).
 */
@Component
public class CertificatePdfGenerator {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    public byte[] generatePdf(Certificate certificate) {
        String studentName = sanitizePdfText(certificate.getStudentName());
        String courseTitle = sanitizePdfText(certificate.getCourseTitle());
        String certUuid = certificate.getCertificateUuid() != null
                ? certificate.getCertificateUuid().toString()
                : "N/A";
        String issuedDate = certificate.getIssuedAt() != null
                ? DATE_FORMATTER.format(certificate.getIssuedAt().toLocalDate())
                : "N/A";

        String contentStream = buildPageContent(studentName, courseTitle, issuedDate, certUuid);
        byte[] contentBytes = contentStream.getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();

        writeAscii(out, "%PDF-1.4\n");

        // 1: Catalog
        offsets.add(out.size());
        writeAscii(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        // 2: Pages
        offsets.add(out.size());
        writeAscii(out, "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");

        // 3: Page (A4 Landscape: 842 x 595 pt)
        offsets.add(out.size());
        writeAscii(out, "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 842 595] "
                + "/Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>\nendobj\n");

        // 4: Font Helvetica-Bold
        offsets.add(out.size());
        writeAscii(out, "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n");

        // 5: Font Helvetica
        offsets.add(out.size());
        writeAscii(out, "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");

        // 6: Page Content Stream
        offsets.add(out.size());
        writeAscii(out, "6 0 obj\n<< /Length " + contentBytes.length + " >>\nstream\n");
        out.writeBytes(contentBytes);
        writeAscii(out, "\nendstream\nendobj\n");

        // XRef Table
        int xrefOffset = out.size();
        writeAscii(out, "xref\n0 " + (offsets.size() + 1) + "\n");
        writeAscii(out, "0000000000 65535 f \n");
        for (Integer offset : offsets) {
            writeAscii(out, String.format("%010d 00000 n \n", offset));
        }

        // Trailer
        writeAscii(out, "trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\n");
        writeAscii(out, "startxref\n" + xrefOffset + "\n%%EOF\n");

        return out.toByteArray();
    }

    private String buildPageContent(String studentName, String courseTitle, String issuedDate, String certUuid) {
        return "0.11 0.25 0.45 RG 4 w 36 36 770 523 re S\n"
                + "0.78 0.62 0.22 RG 1.5 w 48 48 746 499 re S\n"
                + "BT /F1 18 Tf 0.11 0.25 0.45 rg 325 495 Td (BRAINZONE LMS) Tj ET\n"
                + "BT /F1 32 Tf 0.11 0.25 0.45 rg 175 435 Td (CERTIFICATE OF COMPLETION) Tj ET\n"
                + "BT /F2 14 Tf 0.30 0.30 0.30 rg 310 385 Td (This is proudly presented to) Tj ET\n"
                + "BT /F1 26 Tf 0.05 0.05 0.05 rg 200 330 Td (" + studentName + ") Tj ET\n"
                + "BT /F2 14 Tf 0.30 0.30 0.30 rg 260 285 Td (for successfully completing the course) Tj ET\n"
                + "BT /F1 20 Tf 0.11 0.25 0.45 rg 170 240 Td (" + courseTitle + ") Tj ET\n"
                + "BT /F2 12 Tf 0.35 0.35 0.35 rg 90 120 Td (Issued Date: " + issuedDate + ") Tj ET\n"
                + "BT /F2 12 Tf 0.35 0.35 0.35 rg 90 95 Td (Certificate UUID: " + certUuid + ") Tj ET\n"
                + "BT /F2 11 Tf 0.40 0.40 0.40 rg 90 70 Td (Verify at: /verify/" + certUuid + ") Tj ET\n";
    }

    private String sanitizePdfText(String input) {
        if (input == null || input.isBlank()) {
            return "N/A";
        }
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
        StringBuilder sb = new StringBuilder(normalized.length());
        for (char c : normalized.toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c >= 32 && c <= 126) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().trim();
    }

    private void writeAscii(ByteArrayOutputStream out, String s) {
        out.writeBytes(s.getBytes(StandardCharsets.US_ASCII));
    }
}
