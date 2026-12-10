package com.brainzone.enrollment.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.minio.MinioClient;

/**
 * Khởi tạo MinIO Java SDK Client cho lưu trữ chứng chỉ PDF bất biến (DES-SRV-04 §6.4).
 */
@Configuration
public class MinioConfig {

    @Bean
    public MinioClient minioClient(
            @Value("${minio.endpoint:http://localhost:9000}") String endpoint,
            @Value("${minio.access-key:lms_minio_admin}") String accessKey,
            @Value("${minio.secret-key:lms_minio_secure_pass_2026}") String secretKey
    ) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
