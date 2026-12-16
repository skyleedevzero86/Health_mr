package com.sleekydz86.core.ai;

import com.anthropic.models.messages.Model;
import com.sleekydz86.core.ai.job.AiJobRunService;
import com.sleekydz86.core.ai.job.AiJobRunner;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import com.sleekydz86.core.ai.ops.AiOpsAdminService;
import com.sleekydz86.core.ai.ops.AiOpsScheduler;
import com.sleekydz86.core.ai.store.JdbcAiBudgetLedger;
import com.sleekydz86.core.ai.store.JdbcAiControlGate;
import com.sleekydz86.core.audit.service.AuditService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;

@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    private static final Clock CLOCK = Clock.systemUTC();

    @Bean
    public AiPromptMasker aiPromptMasker() {
        return new AiPromptMasker();
    }

    @Bean
    public AiDataPolicy aiDataPolicy(AiPromptMasker masker) {
        return new AiDataPolicy(masker);
    }

    @Bean
    public AiMetrics aiMetrics(ObjectProvider<MeterRegistry> registry) {
        return new AiMetrics(registry.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean
    public JdbcAiControlGate aiControlGate(@Qualifier("mysqlDataSource") DataSource dataSource) {
        return new JdbcAiControlGate(new JdbcTemplate(dataSource));
    }

    @Bean
    public JdbcAiBudgetLedger aiBudgetLedger(@Qualifier("mysqlDataSource") DataSource dataSource,
            @Qualifier("mysqlTransactionManager") PlatformTransactionManager transactionManager,
            AiProperties properties, AiMetrics metrics) {
        return new JdbcAiBudgetLedger(new JdbcTemplate(dataSource), new TransactionTemplate(transactionManager), properties, CLOCK,
                metrics);
    }

    @Bean(destroyMethod = "shutdown")
    public AiGateway aiGateway(AiProperties properties, AiDataPolicy policy, JdbcAiControlGate controlGate,
            JdbcAiBudgetLedger ledger, AiMetrics metrics) {
        return new AiGateway(clients(properties), properties, policy, controlGate, ledger, metrics, CLOCK);
    }

    @Bean
    public AiJobRunService aiJobRunService(@Qualifier("mysqlDataSource") DataSource dataSource,
            AiProperties properties) {
        return new AiJobRunService(new JdbcTemplate(dataSource), properties);
    }

    @Bean
    public AiJobRunner aiJobRunner(AiJobRunService runService) {
        return new AiJobRunner(runService);
    }

    @Bean
    public AiReviewItemService aiReviewItemService(@Qualifier("mysqlDataSource") DataSource dataSource,
            AiPromptMasker masker) {
        return new AiReviewItemService(new JdbcTemplate(dataSource), masker);
    }

    @Bean
    public AiOpsScheduler aiOpsScheduler(AiGateway gateway, JdbcAiControlGate controlGate,
            JdbcAiBudgetLedger ledger, AiJobRunner jobRunner, AiProperties properties) {
        return new AiOpsScheduler(gateway, controlGate, ledger, CLOCK, jobRunner,
                properties.getHealth().getInterval());
    }

    @Bean
    public AiOpsAdminService aiOpsAdminService(AiGateway gateway, JdbcAiControlGate controlGate,
            JdbcAiBudgetLedger ledger, AiJobRunService jobRunService, AiReviewItemService reviewItemService,
            AiOpsScheduler scheduler, AuditService auditService, AiPromptMasker masker,
            @Qualifier("mysqlDataSource") DataSource dataSource,
            @Qualifier("mysqlTransactionManager") PlatformTransactionManager transactionManager) {
        return new AiOpsAdminService(gateway, controlGate, ledger, jobRunService, reviewItemService, scheduler,
                auditService, masker, new JdbcTemplate(dataSource), new TransactionTemplate(transactionManager));
    }

    public Map<AiProvider, AiTextClient> clients(AiProperties properties) {
        Map<AiProvider, AiTextClient> clients = new EnumMap<>(AiProvider.class);
        if (properties.getAnthropic().isConfigured()) {
            clients.put(AiProvider.ANTHROPIC, new ChatModelTextClient(AiProvider.ANTHROPIC, anthropicModel(properties)));
        }
        if (properties.getOpenai().isConfigured()) {
            clients.put(AiProvider.OPENAI, new ChatModelTextClient(AiProvider.OPENAI, openAiModel(properties)));
        }
        return clients;
    }

    private AnthropicChatModel anthropicModel(AiProperties properties) {
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .apiKey(properties.getAnthropic().getApiKey())
                .model(Model.of(properties.getAnthropic().getModel()))
                .maxTokens(properties.getMaxTokens())
                .timeout(properties.getTimeout())
                .maxRetries(0)
                .build();
        return AnthropicChatModel.builder().options(options).build();
    }

    private OpenAiChatModel openAiModel(AiProperties properties) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .apiKey(properties.getOpenai().getApiKey())
                .model(properties.getOpenai().getModel())
                .maxCompletionTokens(properties.getMaxTokens())
                .timeout(properties.getTimeout())
                .maxRetries(0)
                .build();
        return OpenAiChatModel.builder().options(options).build();
    }
}
