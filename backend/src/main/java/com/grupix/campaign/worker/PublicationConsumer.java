package com.grupix.campaign.worker;

import com.grupix.campaign.PublishingProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Consome a fila de publicações com {@code consumers} threads virtuais. Cada mensagem é confirmada
 * (XACK) depois de processada, com sucesso ou não: o resultado já está no banco.
 */
@Component
@WorkerRole
public class PublicationConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(PublicationConsumer.class);

    private final PublicationQueue queue;
    private final PublicationProcessor processor;
    private final PublishingProperties props;
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean running;

    public PublicationConsumer(PublicationQueue queue, PublicationProcessor processor, PublishingProperties props) {
        this.queue = queue;
        this.processor = processor;
        this.props = props;
    }

    @Override
    public void start() {
        if (props.consumers() <= 0) {
            return;
        }
        running = true;
        String host = System.getenv().getOrDefault("HOSTNAME", "local");
        for (int i = 0; i < props.consumers(); i++) {
            String name = host + "-" + i;
            threads.add(Thread.ofVirtual().name("publication-consumer-" + i).start(() -> loop(name)));
        }
        log.info("Worker de publicações iniciado com {} consumidores", props.consumers());
    }

    private void loop(String consumer) {
        boolean groupReady = false;
        while (running) {
            if (!groupReady) {
                try {
                    queue.ensureGroup();
                    groupReady = true;
                } catch (RuntimeException ex) {
                    log.warn("Fila de publicações indisponível: {}", rootMessage(ex));
                    sleep();
                    continue;
                }
            }
            try {
                for (PublicationQueue.Message m : queue.read(consumer, 1, Duration.ofSeconds(2))) {
                    try {
                        UUID id = m.publicationId();
                        if (id != null) {
                            processor.process(id);
                        }
                    } catch (RuntimeException ex) {
                        log.error("Erro ao processar mensagem da fila", ex);
                    } finally {
                        queue.ack(m.recordId());
                    }
                }
            } catch (RuntimeException ex) {
                if (!running) {
                    return;
                }
                log.warn("Falha ao ler a fila de publicações: {}", rootMessage(ex));
                groupReady = false; // ex.: a fila foi apagada (NOGROUP): recria o grupo
                sleep();
            }
        }
    }

    private static String rootMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop() {
        running = false;
        for (Thread t : threads) {
            try {
                t.join(5000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
