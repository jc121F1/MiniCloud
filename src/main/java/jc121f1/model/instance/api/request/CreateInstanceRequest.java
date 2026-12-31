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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** cpu is measured in whole CPUs, memory in MiB. Tags, arguments and environment are stored in clear text. */
@Builder(toBuilder = true)
@JsonIgnoreProperties("accountId")
public record CreateInstanceRequest(@NotBlank(message = "required")
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String name,
                                    @JsonDeserialize(using = WholeNumberDeserializer.class)
                                    @Positive(message = "must_be_positive") Integer cpu,
                                    @JsonDeserialize(using = WholeNumberDeserializer.class)
                                    @Positive(message = "must_be_positive") Integer memory,
                                    @Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "invalid_format")
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String clientToken,
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String image,
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String command,
                                    @JsonDeserialize(contentUsing = StrictStringDeserializer.class)
                                    List<String> args,
                                    @JsonDeserialize(contentUsing = StrictStringDeserializer.class)
                                    Map<String, String> env,
                                    @JsonDeserialize(using = PortDeserializer.class)
                                    Integer containerPort,
                                    @JsonDeserialize(using = PortDeserializer.class)
                                    Integer hostPort,
                                    @JsonDeserialize(using = StrictStringDeserializer.class)
                                    String instanceType,
                                    @JsonDeserialize(contentUsing = StrictStringDeserializer.class)
                                    Map<String, String> tags,
                                    @JsonDeserialize(using = StrictStringDeserializer.class) String volumeId,
                                    @JsonDeserialize(using = StrictStringDeserializer.class) String mountPath,
                                    @JsonDeserialize(using = StrictStringDeserializer.class) String networkId,
                                    @JsonDeserialize(using = StrictStringDeserializer.class) String keyPairId) {

    private static final String INVALID_STRING = "\u0000";

    /** Existing callers using explicit limits may omit type and tags. */
    public CreateInstanceRequest(String name, int cpu, int memory, String clientToken, String image, String command,
                                 List<String> args, Map<String, String> env, Integer containerPort, Integer hostPort) {
        this(name, cpu, memory, clientToken, image, command, args, env, containerPort, hostPort, null, Map.of(), null, null, null, null);
    }

    public CreateInstanceRequest {
        // Preserve the original positive-number violations for missing raw limits.
        if (instanceType == null) {
            cpu = java.util.Objects.requireNonNullElse(cpu, 0);
            memory = java.util.Objects.requireNonNullElse(memory, 0);
        }
        // Convert null elements to invalid input for validation after authorization.
        args = args == null ? List.of() : List.copyOf(args.stream()
                .map(value -> value == null ? INVALID_STRING : value).toList());
        env = Map.copyOf(normalizedEntries(env));
        tags = Map.copyOf(normalizedEntries(tags));
    }

    private static Map<String, String> normalizedEntries(Map<String, String> input) {
        Map<String, String> entries = new LinkedHashMap<>();
        if (input != null) {
            input.forEach((key, value) -> entries.put(key == null ? INVALID_STRING : key,
                    value == null ? INVALID_STRING : value));
        }
        return entries;
    }

    public static class WholeNumberDeserializer extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return parser.getIntValue();
            }
            parser.skipChildren();
            return 0;
        }
    }

    public static final class PortDeserializer extends WholeNumberDeserializer { }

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
