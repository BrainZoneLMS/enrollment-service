package com.brainzone.enrollment.scheduler;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.brainzone.enrollment.config.RabbitMqConfig;
import com.brainzone.enrollment.entity.OutboxEvent;
import com.brainzone.enrollment.enums.OutboxStatus;
import com.brainzone.enrollment.event.EnrollmentEventFactory;
import com.brainzone.enrollment.repository.OutboxEventRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Transactional Outbox Poller (ADR-002, DES-SRV-04 §6.1):
 * Quét định kỳ mỗi 5 giây tối đa 50 bản ghi PENDING và publish lên Topic Exchange `lms.events`
 * với routing key CHÍNH XÁC (KHÔNG tiền tố `lms.`):
 * - ENROLLMENT_CREATED -> enrollment.course.created
 * - COURSE_COMPLETED   -> enrollment.course.completed
 * - CERTIFICATE_ISSUED -> enrollment.certificate.issued
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxPoller {

    private static final int MAX_RETRY_COUNT = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void pollAndPublishPendingEvents() {
        List<OutboxEvent> pending = outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }

        for (OutboxEvent event : pending) {
            publishSingleEvent(event);
        }
    }

    public static String resolveRoutingKey(String eventType) {
        if (eventType == null) {
            throw new IllegalArgumentException("Outbox eventType must not be null");
        }
        return switch (eventType) {
            case EnrollmentEventFactory.EVENT_ENROLLMENT_CREATED -> RabbitMqConfig.RK_ENROLLMENT_CREATED;
            case EnrollmentEventFactory.EVENT_COURSE_COMPLETED -> RabbitMqConfig.RK_COURSE_COMPLETED;
            case EnrollmentEventFactory.EVENT_CERTIFICATE_ISSUED -> RabbitMqConfig.RK_CERTIFICATE_ISSUED;
            default -> throw new IllegalArgumentException("Unsupported outbox eventType: " + eventType);
        };
    }

    private void publishSingleEvent(OutboxEvent event) {
        try {
            String routingKey = resolveRoutingKey(event.getEventType());

            MessageProperties props = new MessageProperties();
            props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            props.setContentEncoding(StandardCharsets.UTF_8.name());
            props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            props.setMessageId(event.getId() != null ? event.getId().toString() : null);

            Message message = new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), props);
            rabbitTemplate.send(RabbitMqConfig.LMS_EVENTS_EXCHANGE, routingKey, message);

            event.setStatus(OutboxStatus.SENT);
            event.setProcessedAt(OffsetDateTime.now());
            event.setLastError(null);
            outboxEventRepository.save(event);

            log.info("Published outbox event id={} type={} to exchange={} routingKey={}",
                    event.getId(), event.getEventType(), RabbitMqConfig.LMS_EVENTS_EXCHANGE, routingKey);
        } catch (Exception ex) {
            int retries = (event.getRetryCount() != null ? event.getRetryCount() : 0) + 1;
            event.setRetryCount(retries);
            event.setLastError(ex.getMessage());
            if (retries >= MAX_RETRY_COUNT) {
                event.setStatus(OutboxStatus.FAILED);
                log.error("Outbox event id={} reached max retries ({}) and marked FAILED: {}",
                        event.getId(), MAX_RETRY_COUNT, ex.getMessage(), ex);
            } else {
                log.warn("Failed to publish outbox event id={} (attempt {}/{}): {}",
                        event.getId(), retries, MAX_RETRY_COUNT, ex.getMessage());
            }
            outboxEventRepository.save(event);
        }
    }
}
