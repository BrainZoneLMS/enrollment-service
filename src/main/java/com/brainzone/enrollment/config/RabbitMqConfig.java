package com.brainzone.enrollment.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình hạ tầng RabbitMQ cho Enrollment & Progress Service (DES-SRV-04 §6.1 & §6.2):
 * - Exchange chính: `lms.events` (Topic Exchange)
 * - Dead-Letter Exchange: `lms.events.dlx`
 * - Queue 1: `enrollment.events.queue` (bind `assessment.quiz.submitted` & `course.content.updated`)
 * - Queue 2: `enrollment.certificate.render.queue` (bind `enrollment.course.completed`)
 */
@Configuration
public class RabbitMqConfig {

    public static final String LMS_EVENTS_EXCHANGE = "lms.events";
    public static final String LMS_EVENTS_DLX = "lms.events.dlx";

    public static final String ENROLLMENT_EVENTS_QUEUE = "enrollment.events.queue";
    public static final String CERTIFICATE_RENDER_QUEUE = "enrollment.certificate.render.queue";

    // Published routing keys (CHÍNH XÁC theo SPEC, KHÔNG có tiền tố lms.)
    public static final String RK_ENROLLMENT_CREATED = "enrollment.course.created";
    public static final String RK_COURSE_COMPLETED = "enrollment.course.completed";
    public static final String RK_CERTIFICATE_ISSUED = "enrollment.certificate.issued";

    // Subscribed routing keys
    public static final String RK_QUIZ_SUBMITTED = "assessment.quiz.submitted";
    public static final String RK_COURSE_UPDATED = "course.content.updated";

    @Bean
    public TopicExchange lmsEventsExchange() {
        return new TopicExchange(LMS_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange lmsEventsDlx() {
        return new DirectExchange(LMS_EVENTS_DLX, true, false);
    }

    @Bean
    public Queue enrollmentEventsQueue() {
        return QueueBuilder.durable(ENROLLMENT_EVENTS_QUEUE)
                .withArgument("x-dead-letter-exchange", LMS_EVENTS_DLX)
                .build();
    }

    @Bean
    public Queue certificateRenderQueue() {
        return QueueBuilder.durable(CERTIFICATE_RENDER_QUEUE)
                .withArgument("x-dead-letter-exchange", LMS_EVENTS_DLX)
                .build();
    }

    @Bean
    public Binding quizSubmittedBinding(Queue enrollmentEventsQueue, TopicExchange lmsEventsExchange) {
        return BindingBuilder.bind(enrollmentEventsQueue).to(lmsEventsExchange).with(RK_QUIZ_SUBMITTED);
    }

    @Bean
    public Binding courseUpdatedBinding(Queue enrollmentEventsQueue, TopicExchange lmsEventsExchange) {
        return BindingBuilder.bind(enrollmentEventsQueue).to(lmsEventsExchange).with(RK_COURSE_UPDATED);
    }

    @Bean
    public Binding certificateRenderBinding(Queue certificateRenderQueue, TopicExchange lmsEventsExchange) {
        return BindingBuilder.bind(certificateRenderQueue).to(lmsEventsExchange).with(RK_COURSE_COMPLETED);
    }
}
