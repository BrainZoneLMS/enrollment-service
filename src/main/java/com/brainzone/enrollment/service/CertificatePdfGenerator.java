package com.brainzone.enrollment.service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import com.brainzone.enrollment.entity.Certificate;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;

/**
 * Sinh tệp PDF 1.4 chuẩn (A4 Landscape 297x210mm) cho Giấy chứng nhận BrainZone LMS
 * bằng OpenHTMLToPDF + SVG Seal + Font Unicode Tiếng Việt nhúng sẵn trong classpath.
 */
@Component
public class CertificatePdfGenerator {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public byte[] generatePdf(Certificate certificate) {
        String studentName = safeText(certificate != null ? certificate.getStudentName() : null, "Học viên BrainZone");
        String courseTitle = safeText(certificate != null ? certificate.getCourseTitle() : null, "Khóa học hoàn thành");
        String certUuid = certificate != null && certificate.getCertificateUuid() != null
                ? certificate.getCertificateUuid().toString()
                : "N/A";
        String issuedDate = certificate != null && certificate.getIssuedAt() != null
                ? DATE_FORMATTER.format(certificate.getIssuedAt().toLocalDate())
                : "N/A";

        String html = buildCertificateHtml(studentName, courseTitle, issuedDate, certUuid);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useSVGDrawer(new BatikSVGDrawer());

            registerClasspathFont(builder, "/fonts/pala.ttf", "CertSerif", 400, FontStyle.NORMAL);
            registerClasspathFont(builder, "/fonts/palab.ttf", "CertSerif", 700, FontStyle.NORMAL);
            registerClasspathFont(builder, "/fonts/palai.ttf", "CertSerif", 400, FontStyle.ITALIC);
            registerClasspathFont(builder, "/fonts/palabi.ttf", "CertSerif", 700, FontStyle.ITALIC);
            registerClasspathFont(builder, "/fonts/arial.ttf", "CertSans", 400, FontStyle.NORMAL);
            registerClasspathFont(builder, "/fonts/arialbd.ttf", "CertSans", 700, FontStyle.NORMAL);
            registerClasspathFont(builder, "/fonts/segoesc.ttf", "CertScript", 400, FontStyle.NORMAL);

            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to render Certificate PDF via OpenHTMLToPDF", ex);
        }
    }

    private void registerClasspathFont(
            PdfRendererBuilder builder,
            String resourcePath,
            String family,
            int weight,
            FontStyle style
    ) {
        if (CertificatePdfGenerator.class.getResource(resourcePath) == null) {
            throw new IllegalStateException("Missing embedded certificate font resource: " + resourcePath);
        }
        builder.useFont(() -> {
            InputStream stream = CertificatePdfGenerator.class.getResourceAsStream(resourcePath);
            if (stream == null) {
                throw new IllegalStateException("Cannot open font resource: " + resourcePath);
            }
            return stream;
        }, family, weight, style, true);
    }

    private String buildCertificateHtml(String studentName, String courseTitle, String issuedDate, String certUuid) {
        String safeStudent = escapeHtml(studentName);
        String safeCourse = escapeHtml(courseTitle);
        String safeDate = escapeHtml(issuedDate);
        String safeUuid = escapeHtml(certUuid);

        // Điều chỉnh cỡ chữ linh hoạt theo độ dài tên học viên & tên khóa học để luôn gọn trong 1 trang A4
        int studentFontPt = studentName.length() > 28 ? 26 : (studentName.length() > 20 ? 31 : 36);
        int courseFontPt = courseTitle.length() > 55 ? 18 : (courseTitle.length() > 36 ? 21 : 25);

        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.0 Strict//EN"
                  "http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd">
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head>
                  <meta http-equiv="Content-Type" content="text/html; charset=UTF-8" />
                  <style type="text/css">
                    @page {
                      size: 297mm 210mm;
                      margin: 0;
                    }
                    * {
                      box-sizing: border-box;
                    }
                    html, body {
                      margin: 0;
                      padding: 0;
                      width: 297mm;
                      height: 210mm;
                      background-color: #fbfaf6;
                      font-family: "CertSerif", serif;
                      color: #172c4d;
                    }
                    .cert-page {
                      position: relative;
                      width: 297mm;
                      height: 210mm;
                      background-color: #fdfcf8;
                      overflow: hidden;
                    }
                    .outer-border {
                      position: absolute;
                      top: 0;
                      left: 0;
                      width: 297mm;
                      height: 210mm;
                      border: 3.5pt solid #d4a43b;
                    }
                    .inner-border {
                      position: absolute;
                      top: 3mm;
                      left: 3mm;
                      width: 291mm;
                      height: 204mm;
                      border: 1.8pt solid #c38a22;
                    }
                    .corner-tl {
                      position: absolute;
                      top: 3.5mm;
                      left: 3.5mm;
                      width: 44mm;
                      height: 27mm;
                    }
                    .corner-br {
                      position: absolute;
                      bottom: 3.5mm;
                      right: 3.5mm;
                      width: 52mm;
                      height: 32mm;
                    }
                    .bg-waves {
                      position: absolute;
                      left: 0;
                      right: 0;
                      bottom: 3.5mm;
                      width: 297mm;
                      height: 75mm;
                    }
                    .gold-seal {
                      position: absolute;
                      top: 15mm;
                      right: 22mm;
                      width: 46mm;
                      height: 55mm;
                    }
                    .header-block {
                      position: absolute;
                      top: 17mm;
                      left: 28mm;
                      width: 192mm;
                    }
                    .eyebrow {
                      margin: 0 0 3mm 0;
                      color: #c38a22;
                      font-family: "CertSans", sans-serif;
                      font-weight: 700;
                      font-size: 8.5pt;
                      letter-spacing: 2.2pt;
                      text-transform: uppercase;
                    }
                    .title-main {
                      margin: 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-weight: 700;
                      font-size: 54pt;
                      line-height: 0.95;
                      letter-spacing: 1.5pt;
                      text-transform: uppercase;
                    }
                    .title-sub {
                      margin: 2mm 0 5.5mm 0;
                      color: #c38a22;
                      font-family: "CertSerif", serif;
                      font-weight: 400;
                      font-size: 24pt;
                      line-height: 1.0;
                      letter-spacing: 3.8pt;
                      text-transform: uppercase;
                    }
                    .intro-line {
                      margin: 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-size: 15pt;
                      line-height: 1.3;
                    }
                    .recipient-block {
                      position: absolute;
                      top: 79mm;
                      left: 22mm;
                      width: 220mm;
                      text-align: center;
                    }
                    .student-name {
                      margin: 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-size: %dpt;
                      font-weight: 700;
                      font-style: italic;
                      line-height: 1.25;
                    }
                    .ornament-wrap {
                      width: 180mm;
                      margin: 2mm auto 4mm auto;
                      height: 6mm;
                    }
                    .completion-label {
                      margin: 0 0 2mm 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-size: 14.5pt;
                    }
                    .course-title-wrap {
                      display: inline-block;
                      border-bottom: 1.2pt solid #c38a22;
                      padding: 0 8mm 2.5mm 8mm;
                      max-width: 210mm;
                    }
                    .course-title {
                      margin: 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-weight: 700;
                      font-size: %dpt;
                      line-height: 1.25;
                    }
                    .description-text {
                      margin: 4mm 0 0 0;
                      color: #102b55;
                      font-family: "CertSerif", serif;
                      font-size: 12.5pt;
                      line-height: 1.5;
                    }
                    .footer-block {
                      position: absolute;
                      left: 22mm;
                      right: 36mm;
                      bottom: 14mm;
                      width: 239mm;
                    }
                    .footer-table {
                      width: 100%%;
                      border-collapse: collapse;
                    }
                    .footer-left {
                      width: 44%%;
                      vertical-align: bottom;
                      text-align: left;
                    }
                    .footer-right {
                      width: 56%%;
                      vertical-align: bottom;
                      text-align: left;
                      padding-bottom: 1mm;
                    }
                    .sig-mark {
                      font-family: "CertScript", cursive;
                      font-size: 24pt;
                      color: #102b55;
                      line-height: 1.1;
                      margin: 0 0 1mm 4mm;
                    }
                    .sig-line {
                      width: 60mm;
                      border-top: 1pt solid #c38a22;
                      margin-bottom: 2mm;
                    }
                    .sig-org {
                      font-family: "CertSerif", serif;
                      font-weight: 700;
                      font-size: 12pt;
                      color: #102b55;
                      line-height: 1.2;
                    }
                    .sig-sub {
                      font-family: "CertSerif", serif;
                      font-size: 9.5pt;
                      color: #172c4d;
                      margin-top: 0.8mm;
                    }
                    .meta-table {
                      border-collapse: collapse;
                    }
                    .meta-icon-cell {
                      width: 6mm;
                      padding: 1mm 1.5mm 1mm 0;
                      vertical-align: middle;
                    }
                    .meta-text-cell {
                      padding: 1mm 0;
                      vertical-align: middle;
                      font-family: "CertSerif", serif;
                      font-size: 10.5pt;
                      color: #102b55;
                    }
                    .meta-label {
                      font-weight: 700;
                    }
                    .meta-uuid {
                      font-family: "CertSans", sans-serif;
                      font-size: 9.5pt;
                      color: #102b55;
                    }
                  </style>
                </head>
                <body>
                  <div class="cert-page">
                    <!-- Decorative Background Waves -->
                    <div class="bg-waves">
                      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1120 280" width="297mm" height="75mm">
                        <ellipse cx="535" cy="285" rx="340" ry="185" fill="none" stroke="#cdb173" stroke-opacity="0.22" stroke-width="1.5" />
                        <ellipse cx="535" cy="285" rx="430" ry="225" fill="none" stroke="#cdb173" stroke-opacity="0.17" stroke-width="1.5" />
                        <ellipse cx="535" cy="285" rx="520" ry="265" fill="none" stroke="#cdb173" stroke-opacity="0.13" stroke-width="1.5" />
                      </svg>
                    </div>

                    <!-- Double Gold Frame -->
                    <div class="outer-border"></div>
                    <div class="inner-border"></div>

                    <!-- Top-Left Navy & Gold Corner -->
                    <div class="corner-tl">
                      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 150" width="44mm" height="27mm">
                        <polygon points="0,0 240,0 0,150" fill="#d6a43a" />
                        <polygon points="0,0 218,0 0,136" fill="#fff0b2" />
                        <polygon points="0,0 186,0 0,116" fill="#e8bd56" />
                        <polygon points="0,0 156,0 0,97" fill="#173d70" />
                        <polygon points="0,0 118,0 0,74" fill="#071d3d" />
                      </svg>
                    </div>

                    <!-- Bottom-Right Navy & Gold Corner -->
                    <div class="corner-br">
                      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 150" width="52mm" height="32mm">
                        <polygon points="240,150 0,150 240,0" fill="#d6a43a" />
                        <polygon points="240,150 22,150 240,14" fill="#fff0b2" />
                        <polygon points="240,150 54,150 240,34" fill="#e8bd56" />
                        <polygon points="240,150 84,150 240,53" fill="#173d70" />
                        <polygon points="240,150 122,150 240,76" fill="#071d3d" />
                      </svg>
                    </div>

                    <!-- Gold Seal with Ribbons -->
                    <div class="gold-seal">
                      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 180 215" width="46mm" height="55mm">
                        <defs>
                          <linearGradient id="ribbonGrad" x1="0%%" y1="0%%" x2="100%%" y2="0%%">
                            <stop offset="0%%" stop-color="#bd8524" />
                            <stop offset="50%%" stop-color="#fff0a8" />
                            <stop offset="100%%" stop-color="#d6a23a" />
                          </linearGradient>
                          <radialGradient id="sealInnerGrad" cx="35%%" cy="28%%" r="70%%">
                            <stop offset="0%%" stop-color="#fff6c8" />
                            <stop offset="68%%" stop-color="#e9c66c" />
                            <stop offset="100%%" stop-color="#bd8424" />
                          </radialGradient>
                        </defs>
                        <g transform="translate(65,120) rotate(13)">
                          <polygon points="-18,0 18,0 18,86 0,68 -18,86" fill="url(#ribbonGrad)" />
                        </g>
                        <g transform="translate(115,120) rotate(-13)">
                          <polygon points="-18,0 18,0 18,86 0,68 -18,86" fill="url(#ribbonGrad)" />
                        </g>
                        <circle cx="90" cy="75" r="66" fill="#e6ba53" stroke="#c38a22" stroke-width="2" />
                        <circle cx="90" cy="75" r="61" fill="none" stroke="#fff3be" stroke-width="4" stroke-dasharray="6 4" />
                        <circle cx="90" cy="75" r="53" fill="url(#sealInnerGrad)" stroke="#b98520" stroke-width="2" />
                        <circle cx="90" cy="75" r="46" fill="none" stroke="#fff5c6" stroke-width="1.5" />
                        <polygon points="90,39 93,47 101,50 93,53 90,61 87,53 79,50 87,47" fill="#805817" />
                        <text x="90" y="75" text-anchor="middle" font-family="CertSans, sans-serif" font-size="10.5" font-weight="bold" letter-spacing="1.2" fill="#805817">BRAINZONE</text>
                        <text x="90" y="99" text-anchor="middle" font-family="CertSerif, serif" font-size="22" font-weight="bold" fill="#805817">LMS</text>
                      </svg>
                    </div>

                    <!-- Header -->
                    <div class="header-block">
                      <p class="eyebrow">BRAINZONE LEARNING MANAGEMENT SYSTEM</p>
                      <h1 class="title-main">CERTIFICATE</h1>
                      <p class="title-sub">OF ACHIEVEMENT</p>
                      <p class="intro-line">This is to certify that</p>
                    </div>

                    <!-- Recipient & Course -->
                    <div class="recipient-block">
                      <p class="student-name">%s</p>
                      <div class="ornament-wrap">
                        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 680 22" width="180mm" height="6mm">
                          <line x1="20" y1="11" x2="328" y2="11" stroke="#c38a22" stroke-width="1.2" />
                          <polygon points="340,4 347,11 340,18 333,11" fill="#f4dc8b" stroke="#c38a22" stroke-width="1.2" />
                          <line x1="352" y1="11" x2="660" y2="11" stroke="#c38a22" stroke-width="1.2" />
                        </svg>
                      </div>
                      <p class="completion-label">has successfully completed the course</p>
                      <div class="course-title-wrap">
                        <p class="course-title">%s</p>
                      </div>
                      <p class="description-text">
                        and has met the requirements for this course.<br />
                        This certificate is proudly presented by BrainZone.
                      </p>
                    </div>

                    <!-- Footer Signature & Verification Metadata -->
                    <div class="footer-block">
                      <table class="footer-table">
                        <tr>
                          <td class="footer-left">
                            <div class="sig-mark">BrainZone</div>
                            <div class="sig-line"></div>
                            <div class="sig-org">BrainZone</div>
                            <div class="sig-sub">Certificate Issuing Authority</div>
                          </td>
                          <td class="footer-right">
                            <table class="meta-table">
                              <tr>
                                <td class="meta-icon-cell">
                                  <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 18 18" width="4.2mm" height="4.2mm">
                                    <rect x="2" y="3" width="14" height="12" rx="1.5" fill="none" stroke="#c38a22" stroke-width="1.6" />
                                    <line x1="2" y1="7" x2="16" y2="7" stroke="#c38a22" stroke-width="1.4" />
                                    <line x1="6" y1="1.5" x2="6" y2="4.5" stroke="#c38a22" stroke-width="1.6" />
                                    <line x1="12" y1="1.5" x2="12" y2="4.5" stroke="#c38a22" stroke-width="1.6" />
                                  </svg>
                                </td>
                                <td class="meta-text-cell">
                                  <span class="meta-label">Date Issued:</span> %s
                                </td>
                              </tr>
                              <tr>
                                <td class="meta-icon-cell">
                                  <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 18 18" width="4.2mm" height="4.2mm">
                                    <polygon points="9,2 16,9 9,16 2,9" fill="#f4dc8b" stroke="#c38a22" stroke-width="1.6" />
                                  </svg>
                                </td>
                                <td class="meta-text-cell">
                                  <span class="meta-label">Certificate ID:</span> <span class="meta-uuid">%s</span>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                      </table>
                    </div>
                  </div>
                </body>
                </html>
                """.formatted(studentFontPt, courseFontPt, safeStudent, safeCourse, safeDate, safeUuid);
    }

    private String safeText(String input, String fallback) {
        if (input == null || input.isBlank()) {
            return fallback;
        }
        return input.trim();
    }

    private String escapeHtml(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
