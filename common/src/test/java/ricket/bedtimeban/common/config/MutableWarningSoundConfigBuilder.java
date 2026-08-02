package ricket.bedtimeban.common.config;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

public final class MutableWarningSoundConfigBuilder implements WarningSoundConfig.Builder {
    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private final Map<String, Object> values = new LinkedHashMap<>();

    @Override
    public Supplier<String> defineString(String path, String defaultValue, String... comments) {
        definitions.put(path, new Definition(defaultValue, null, null, comments));
        values.put(path, defaultValue);
        return () -> (String) values.get(path);
    }

    @Override
    public DoubleSupplier defineDouble(
        String path,
        double defaultValue,
        double minimum,
        double maximum,
        String... comments
    ) {
        definitions.put(path, new Definition(defaultValue, minimum, maximum, comments));
        values.put(path, defaultValue);
        return () -> (double) values.get(path);
    }

    public Map<String, Definition> definitions() {
        return definitions;
    }

    public void setString(String path, String value) {
        values.put(path, value);
    }

    public void setDouble(String path, double value) {
        values.put(path, value);
    }

    public record Definition(Object defaultValue, Double minimum, Double maximum, String[] comments) {
        public Definition {
            comments = Arrays.copyOf(comments, comments.length);
        }

        @Override
        public String[] comments() {
            return Arrays.copyOf(comments, comments.length);
        }
    }
}
