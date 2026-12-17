package com.grupix.group;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;

@Configuration
class GroupSyncConfig {

    /**
     * Executor da sincronização de grupos: em produção, uma thread virtual por sincronização
     * (a chamada à Evolution pode levar minutos); nos testes, síncrono para resultados determinísticos.
     */
    @Bean
    TaskExecutor groupSyncExecutor(@Value("${grupix.groups.sync-async:true}") boolean async) {
        if (!async) {
            return new SyncTaskExecutor();
        }
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("group-sync-");
        executor.setVirtualThreads(true);
        executor.setConcurrencyLimit(8);
        return executor;
    }
}
