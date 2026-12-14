package com.pbi.imdi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.core.io.DefaultResourceLoader;

class ControlMRunnerTest {
    @Test void launchesSelectedFeedWithResolvedInputAndStableIdentity() throws Exception {
        JobLauncher launcher = mock(JobLauncher.class);
        Job job = mock(Job.class);
        var execution = new JobExecution(1L);
        execution.setStatus(BatchStatus.COMPLETED);
        when(launcher.run(eq(job), any(JobParameters.class))).thenReturn(execution);
        var properties = new ImdiProperties();
        var feed = new ImdiProperties.Feed();
        feed.setProduct("Equity"); feed.setDataType("Price"); feed.setMarket("AP");
        feed.setInbound(Path.of("incoming/equity"));
        properties.getFeeds().put("equity-price-ap", feed);
        var runner = new ControlMRunner(launcher, Map.of("loadResponse", job),
                new FeedRegistry(properties, new DefaultResourceLoader()), mock(JobRepository.class), "Asia/Singapore");
        runner.run(new DefaultApplicationArguments("--job=load-response", "--feed=equity-price-ap", "--businessDate=2026-12-14"));
        var parameters = ArgumentCaptor.forClass(JobParameters.class);
        verify(launcher).run(eq(job), parameters.capture());
        assertThat(parameters.getValue().getString("feed")).isEqualTo("equity-price-ap");
        assertThat(parameters.getValue().getString("market")).isEqualTo("AP");
        assertThat(parameters.getValue().getString("input"))
                .isEqualTo(Path.of("incoming/equity/Equity_Price_AP_20261214.out").toAbsolutePath().normalize().toString());
        assertThat(parameters.getValue().getParameters()).doesNotContainKeys("run.id", "timestamp");
        assertThat(runner.getExitCode()).isZero();
    }

    @Test void rejectsRoutingOverridesBeforeLaunchingJob() {
        JobLauncher launcher = mock(JobLauncher.class);
        var runner = new ControlMRunner(launcher, Map.of(),
                new FeedRegistry(new ImdiProperties(), new DefaultResourceLoader()), mock(JobRepository.class), "Asia/Singapore");
        assertThatThrownBy(() -> runner.run(new DefaultApplicationArguments("--job=generate-soi",
                "--feed=bonds-price-us", "--businessDate=2026-12-14", "--market=AP")))
                .hasMessageContaining("routing is configured in the feed");
        verifyNoInteractions(launcher);
    }

    @Test void retainsProcessingDateAcrossManualRestart() throws Exception {
        JobLauncher launcher = mock(JobLauncher.class);
        JobRepository repository = mock(JobRepository.class);
        Job job = mock(Job.class);
        when(job.getName()).thenReturn("load-response");
        var originalParameters = new org.springframework.batch.core.JobParametersBuilder()
                .addString("processingDate", "2026-12-14", false).toJobParameters();
        when(repository.getLastJobExecution(eq("load-response"), any(JobParameters.class)))
                .thenReturn(new JobExecution(1L, originalParameters));
        var complete = new JobExecution(2L);
        complete.setStatus(BatchStatus.COMPLETED);
        when(launcher.run(eq(job), any(JobParameters.class))).thenReturn(complete);
        var properties = new ImdiProperties();
        var feed = new ImdiProperties.Feed();
        feed.setProduct("Bonds"); feed.setDataType("Price"); feed.setMarket("US");
        properties.getFeeds().put("bonds-price-us", feed);
        var runner = new ControlMRunner(launcher, Map.of("loadResponse", job),
                new FeedRegistry(properties, new DefaultResourceLoader()), repository, "Asia/Singapore");
        runner.run(new DefaultApplicationArguments("--job=load-response", "--feed=bonds-price-us", "--businessDate=2026-12-13"));
        var parameters = ArgumentCaptor.forClass(JobParameters.class);
        verify(launcher).run(eq(job), parameters.capture());
        assertThat(parameters.getValue().getString("processingDate")).isEqualTo("2026-12-14");
        assertThat(parameters.getValue().getParameters().get("processingDate").isIdentifying()).isFalse();
    }
}
