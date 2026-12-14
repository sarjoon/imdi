package com.pbi.imdi;

import java.util.Map;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class BatchConfiguration {
    @Bean
    Job generateSoi(JobRepository repository, @Qualifier("generateSoiStep") Step step) {
        return new JobBuilder("generate-soi", repository).start(step).build();
    }
    @Bean
    Job loadResponse(JobRepository repository, @Qualifier("loadResponseStep") Step step) {
        return new JobBuilder("load-response", repository).start(step).build();
    }
    @Bean
    Step generateSoiStep(JobRepository repository, PlatformTransactionManager transactionManager,
                         @Qualifier("soiTasklet") Tasklet tasklet) {
        return new StepBuilder("generate-soi", repository).tasklet(tasklet, transactionManager).build();
    }
    @Bean
    Step loadResponseStep(JobRepository repository, PlatformTransactionManager transactionManager,
                          @Qualifier("responseTasklet") Tasklet tasklet) {
        return new StepBuilder("load-response", repository).tasklet(tasklet, transactionManager).build();
    }
    @Bean
    @StepScope
    Tasklet soiTasklet(BatchOperations operations,
                       @Value("#{jobParameters}") Map<String, Object> parameters) {
        return (contribution, context) -> {
            int count = operations.generateSoi(parameters);
            for (int i = 0; i < count; i++) contribution.incrementReadCount();
            contribution.incrementWriteCount(count);
            return RepeatStatus.FINISHED;
        };
    }
    @Bean
    @StepScope
    Tasklet responseTasklet(BatchOperations operations,
                            @Value("#{jobParameters}") Map<String, Object> parameters) {
        return (contribution, context) -> {
            var result = operations.loadResponse(parameters);
            for (int i = 0; i < result.securities(); i++) contribution.incrementReadCount();
            contribution.incrementWriteCount(result.records());
            return RepeatStatus.FINISHED;
        };
    }
}
