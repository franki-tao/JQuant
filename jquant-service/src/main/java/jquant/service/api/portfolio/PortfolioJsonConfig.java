package jquant.service.api.portfolio;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import jquant.portfolio.MarketDataSnapshot;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** Never silently discard a misspelled shock, an extra side, or a second as-of date. */
@Configuration(proxyBeanMethods = false)
class PortfolioJsonConfig implements WebMvcConfigurer {
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (var converter : converters) {
            if (converter instanceof MappingJackson2HttpMessageConverter json) {
                var strict = json.getObjectMapper().copy()
                        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
                for (Class<?> type : List.of(PortfolioRequest.class, MarketDataSnapshot.class)) {
                    json.registerObjectMappersForType(type, mappings -> {
                        mappings.put(MediaType.APPLICATION_JSON, strict);
                        mappings.put(MediaType.valueOf("application/*+json"), strict);
                    });
                }
            }
        }
    }
}
