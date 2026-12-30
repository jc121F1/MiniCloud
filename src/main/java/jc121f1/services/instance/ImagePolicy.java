package jc121f1.services.instance;

import jc121f1.common.validation.FieldViolation;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.exceptions.ValidationException;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

record ImagePolicy(String defaultImage, Set<String> allowed) {
    ImagePolicy {
        allowed = Set.copyOf(allowed);
        if (!allowed.contains(defaultImage) || allowed.stream().anyMatch(image ->
                !image.matches("[a-z0-9][a-z0-9._/-]*(?::[0-9]+/[a-z0-9._/-]+)?"
                        + "(?::[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}|@sha256:[a-f0-9]{64})?"))) {
            throw new IllegalArgumentException("Configure valid allowed images including the default image");
        }
    }

    static ImagePolicy configured() {
        String fallback = System.getProperty("minicloud.instance.default-image", Instance.LEGACY_IMAGE);
        String allowed = System.getProperty("minicloud.instance.allowed-images", Instance.LEGACY_IMAGE);
        return new ImagePolicy(fallback, Arrays.stream(allowed.split(",", -1))
                .map(String::strip).collect(Collectors.toSet()));
    }

    String select(String requested) {
        String image = requested == null ? defaultImage : requested;
        if (!allowed.contains(image)) {
            throw new ValidationException("Image is not allowed", List.of(new FieldViolation("image", "not_allowed")));
        }
        return image;
    }
}
