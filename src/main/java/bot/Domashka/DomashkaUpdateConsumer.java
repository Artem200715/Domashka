package bot.Domashka;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class DomashkaUpdateConsumer implements LongPollingUpdateConsumer {

    private static final Logger log = LoggerFactory.getLogger(DomashkaUpdateConsumer.class);

    private final DomashkaUpdateProcessor updateProcessor;
    private final ExecutorService workers;
    private final ConcurrentMap<Long, CompletableFuture<Void>> chatTails = new ConcurrentHashMap<>();

    public DomashkaUpdateConsumer(DomashkaUpdateProcessor updateProcessor,
                                  @Value("${bot.processing.threads:16}") int threads) {
        this.updateProcessor = updateProcessor;
        int workerCount = Math.max(1, Math.min(threads, 32));
        AtomicInteger threadNumber = new AtomicInteger();
        this.workers = Executors.newFixedThreadPool(workerCount, runnable -> {
            Thread thread = new Thread(runnable, "domashka-update-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public void consume(List<Update> updates) {
        if (updates == null) return;
        for (Update update : updates) {
            long chatId = chatId(update);
            if (chatId != 0) enqueue(chatId, update);
        }
    }

    private void enqueue(long chatId, Update update) {
        chatTails.compute(chatId, (key, previous) -> {
            CompletableFuture<Void> base = previous == null
                    ? CompletableFuture.completedFuture(null)
                    : previous;
            CompletableFuture<Void> next = base.handle((ignored, error) -> null)
                    .thenRunAsync(() -> {
                        try {
                            updateProcessor.process(update);
                        } catch (Throwable error) {
                            log.error("Не удалось обработать update {}", update.getUpdateId(), error);
                        }
                    }, workers);
            next.whenComplete((ignored, error) -> chatTails.remove(key, next));
            return next;
        });
    }

    private static long chatId(Update update) {
        if (update.hasMessage() && update.getMessage().getChatId() != null) {
            return update.getMessage().getChatId();
        }
        if (update.hasCallbackQuery() && update.getCallbackQuery().getMessage() != null
                && update.getCallbackQuery().getMessage().getChatId() != null) {
            return update.getCallbackQuery().getMessage().getChatId();
        }
        return 0;
    }

    @PreDestroy
    public void shutdown() {
        workers.shutdownNow();
    }
}
