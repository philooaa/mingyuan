package com.ruoyi.system.finance;

import com.ruoyi.system.shop.ShopRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import static org.junit.jupiter.api.Assertions.*;

class UnpaidEnrollmentSchedulingTest {
    @Configuration
    @EnableScheduling
    static class SchedulingConfiguration {}

    @Test void unpaidOrderServiceRegistersNoAutomaticCancellationTaskEvenWithSchedulingEnabled() {
        try(var context=new AnnotationConfigApplicationContext()) {
            context.register(SchedulingConfiguration.class);
            context.registerBean(ShopRepository.class,()->new ShopRepository(new DriverManagerDataSource()));
            context.registerBean(UnpaidEnrollmentService.class);
            context.refresh();
            assertNotNull(context.getBean(UnpaidEnrollmentService.class));
            assertTrue(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks().isEmpty());
        }
    }
}
