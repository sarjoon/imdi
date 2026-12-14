package com.pbi.imdi;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "imdi.runner.enabled", havingValue = "true", matchIfMissing = true)
public class ControlMRunner implements ApplicationRunner, ExitCodeGenerator {
    private final JobLauncher launcher;
    private final Map<String, Job> jobs;
    private final FeedRegistry feeds;
    private final JobRepository repository;
    private final ZoneId timeZone;
    private int exitCode = 1;
    public ControlMRunner(JobLauncher launcher, Map<String, Job> jobs, FeedRegistry feeds,
                          JobRepository repository, @Value("${imdi.time-zone:Asia/Singapore}") String timeZone) {
        this.launcher = launcher;
        this.jobs = jobs;
        this.feeds = feeds;
        this.repository = repository;
        this.timeZone = ZoneId.of(timeZone);
    }
    @Override
    public void run(ApplicationArguments args) throws Exception {
        String operation = required(args, "job");
        Job job = switch (operation) {
            case "generate-soi" -> jobs.get("generateSoi");
            case "load-response" -> jobs.get("loadResponse");
            default -> throw new IllegalArgumentException("--job must be generate-soi or load-response");
        };
        var parameters = new JobParametersBuilder();
        for (String name : new String[]{"product", "dataType", "market"}) {
            if (args.containsOption(name)) throw new IllegalArgumentException("Use --feed; routing is configured in the feed");
        }
        String feedId = required(args, "feed");
        var feed = feeds.feed(feedId);
        String date = LocalDate.parse(required(args, "businessDate")).toString();
        parameters.addString("feed", feedId).addString("businessDate", date)
                .addString("product", feed.getProduct()).addString("dataType", feed.getDataType())
                .addString("market", feed.getMarket());
        if (operation.equals("load-response")) {
            var input = args.containsOption("input") ? java.nio.file.Path.of(required(args, "input"))
                    : feeds.input(feedId, date);
            parameters.addString("input", input.toAbsolutePath().normalize().toString());
        }
        // F20 is the processing day, which may differ from the market business date.
        // Persist it without changing job identity and retain it across a manual restart.
        var previous = repository.getLastJobExecution(job.getName(), parameters.toJobParameters());
        String requestedDate = args.containsOption("processingDate")
                ? LocalDate.parse(required(args, "processingDate")).toString() : null;
        String savedDate = previous == null ? null : previous.getJobParameters().getString("processingDate");
        if (savedDate != null && requestedDate != null && !savedDate.equals(requestedDate))
            throw new IllegalArgumentException("Cannot change processingDate when restarting the same job instance");
        String processingDate = savedDate != null ? savedDate
                : requestedDate != null ? requestedDate : LocalDate.now(timeZone).toString();
        parameters.addString("processingDate", processingDate, false);
        // No random run ID: the same parameters restart a failed instance and cannot
        // silently reload an already completed instance.
        var execution = launcher.run(job, parameters.toJobParameters());
        exitCode = execution.getStatus() == BatchStatus.COMPLETED ? 0 : 1;
    }
    private static String required(ApplicationArguments args, String name) {
        var values = args.getOptionValues(name);
        if (values == null || values.size() != 1 || values.get(0).isBlank()) {
            throw new IllegalArgumentException("Exactly one --" + name + " is required");
        }
        return values.get(0);
    }
    @Override public int getExitCode() { return exitCode; }
}
