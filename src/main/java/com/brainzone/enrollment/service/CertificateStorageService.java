package com.brainzone.enrollment.service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.http.Method;
import lombok.extern.slf4j.Slf4j;

/**
 * Tích hợp MinIO S3 Object Storage cho tệp PDF chứng chỉ bất biến (DES-SRV-04 §6.4):
 * - Bucket riêng tư: `lms-attachments-private` (tự khởi tạo nếu chưa tồn tại).
 * - Upload PDF tĩnh với Object Key `certificates/{certificateUuid}.pdf`.
 * - Sinh Pre-signed GET URL động (TTL 15 phút) on-the-fly khi học viên/nhà tuyển dụng tải chứng chỉ.
 */
@Service
@Slf4j
public class CertificateStorageService {

    private final MinioClient minioClient;
    private final String bucketName;
    private final int presignedExpiryMinutes;

    @Autowired
    public CertificateStorageService(
            ObjectProvider<MinioClient> minioClientProvider,
            @Value("${minio.bucket-name:lms-attachments-private}") String bucketName,
            @Value("${minio.presigned-url-expiry-minutes:15}") int presignedExpiryMinutes
    ) {
        this.minioClient = minioClientProvider != null ? minioClientProvider.getIfAvailable() : null;
        this.bucketName = bucketName;
        this.presignedExpiryMinutes = presignedExpiryMinutes;
    }

    public CertificateStorageService(MinioClient minioClient, String bucketName, int presignedExpiryMinutes) {
        this.minioClient = minioClient;
        this.bucketName = bucketName;
        this.presignedExpiryMinutes = presignedExpiryMinutes;
    }

    public void uploadPdf(String objectKey, byte[] pdfBytes) {
        if (minioClient == null) {
            throw new IllegalStateException("MinioClient is not configured");
        }
        try {
            ensureBucketExists();
            try (ByteArrayInputStream inputStream = new ByteArrayInputStream(pdfBytes)) {
                minioClient.putObject(
                        PutObjectArgs.builder()
                                .bucket(bucketName)
                                .object(objectKey)
                                .stream(inputStream, pdfBytes.length, -1)
                                .contentType("application/pdf")
                                .build()
                );
            }
            log.info("Uploaded certificate PDF to MinIO: bucket={}, objectKey={}, size={} bytes",
                    bucketName, objectKey, pdfBytes.length);
        } catch (Exception ex) {
            log.error("Failed to upload certificate PDF to MinIO (bucket={}, objectKey={}): {}",
                    bucketName, objectKey, ex.getMessage(), ex);
            throw new IllegalStateException("MinIO upload failed for " + objectKey, ex);
        }
    }

    public String generatePresignedDownloadUrl(String objectKey) {
        if (minioClient == null || objectKey == null || objectKey.isBlank()) {
            return null;
        }
        try {
            return minioClient.getPresignedObjectUrl(
                    GetPresignedObjectUrlArgs.builder()
                            .method(Method.GET)
                            .bucket(bucketName)
                            .object(objectKey)
                            .expiry(presignedExpiryMinutes, TimeUnit.MINUTES)
                            .build()
            );
        } catch (Exception ex) {
            log.warn("Failed to generate MinIO pre-signed URL for objectKey={}: {}", objectKey, ex.getMessage());
            return null;
        }
    }

    public byte[] downloadPdf(String objectKey) {
        if (minioClient == null || objectKey == null || objectKey.isBlank()) {
            return null;
        }
        try (InputStream stream = minioClient.getObject(
                GetObjectArgs.builder()
                        .bucket(bucketName)
                        .object(objectKey)
                        .build()
        )) {
            return stream.readAllBytes();
        } catch (Exception ex) {
            log.warn("Failed to download certificate PDF from MinIO for objectKey={}: {}", objectKey, ex.getMessage());
            return null;
        }
    }

    private void ensureBucketExists() throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            log.info("Created MinIO private bucket: {}", bucketName);
        }
    }
}
