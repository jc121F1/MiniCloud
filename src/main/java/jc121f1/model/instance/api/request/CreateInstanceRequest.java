package jc121f1.model.instance.api.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Builder;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.io.IOException;

@Builder
@JsonIgnoreProperties("accountId")
public record CreateInstanceRequest(@NotBlank(message = "required") String name,
                                    @Positive(message = "must_be_positive") int cpu,
                                    @Positive(message = "must_be_positive") int memory,
                                    @Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "invalid_format")
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String clientToken,
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String image) {

    private static final String INVALID_STRING = "\u0000";

    /** Rejects non-string JSON tokens without coercing them into strings. */
    public static final class StrictStringDeserializer extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                return parser.getText();
            }
            if (parser.hasToken(JsonToken.VALUE_NULL)) {
                return null;
            }
            parser.skipChildren();
            return INVALID_STRING;
        }

        @Override
        public String getNullValue(DeserializationContext context) {
            return null;
        }
    }
}
