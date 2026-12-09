package com.learnai.i18n;

import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

/**
 * Lecture des ANCIENS documents (story #128) : une chaîne stockée là où un {@link LocalizedText} est attendu est lue
 * comme {@code {en}}, une liste comme {@link LocalizedList} {@code {en: [...]}}. Les documents restent lisibles
 * avant la migration {@code 014-localized-content} (seeders exécutés avant les migrations, sauvegarde restaurée).
 */
@Configuration
public class LocalizedTextConversions {

    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return new MongoCustomConversions(List.of(new StringToLocalizedText(), new ListToLocalizedList()));
    }

    @ReadingConverter
    static final class StringToLocalizedText implements Converter<String, LocalizedText> {
        @Override
        public LocalizedText convert(String source) {
            return LocalizedText.of(source);
        }
    }

    @ReadingConverter
    @SuppressWarnings("rawtypes")
    static final class ListToLocalizedList implements Converter<List, LocalizedList> {
        @Override
        public LocalizedList convert(List source) {
            List<String> values = new ArrayList<>();
            for (Object value : source) {
                if (value != null) {
                    values.add(value.toString());
                }
            }
            return LocalizedList.of(values);
        }
    }
}
