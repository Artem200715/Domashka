package bot.Domashka;

import org.springframework.stereotype.Component;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.api.objects.Update;

import java.util.List;

@Component
public class DomashkaUpdateConsumer implements LongPollingUpdateConsumer {

    private final DomashkaUpdateProcessor updateProcessor;

    public DomashkaUpdateConsumer(DomashkaUpdateProcessor updateProcessor) {
        this.updateProcessor = updateProcessor;
    }

    @Override
    public void consume(List<Update> updates) {
        updates.forEach(updateProcessor::process);
    }
}
