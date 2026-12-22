package java.util;

// Joins strings with a delimiter, prefix and suffix (java.util.StringJoiner).
/**
 * Joins strings with a delimiter, an optional prefix and an optional suffix.
 */
public final class StringJoiner {
    private final String prefix;
    private final String delimiter;
    private final String suffix;
    private StringBuilder value;
    private String emptyValue;

    public StringJoiner(CharSequence delimiter) {
        this(delimiter, "", "");
    }

    public StringJoiner(CharSequence delimiter, CharSequence prefix, CharSequence suffix) {
        this.prefix = prefix.toString();
        this.delimiter = delimiter.toString();
        this.suffix = suffix.toString();
        this.emptyValue = this.prefix + this.suffix;
    }

    public StringJoiner setEmptyValue(CharSequence emptyValue) {
        this.emptyValue = emptyValue.toString();
        return this;
    }

    public StringJoiner add(CharSequence newElement) {
        if (value == null) {
            value = new StringBuilder();
        } else {
            value.append(delimiter);
        }
        value.append(String.valueOf(newElement));
        return this;
    }

    public StringJoiner merge(StringJoiner other) {
        if (other.value != null) add(other.value.toString());
        return this;
    }

    public int length() {
        return value == null ? emptyValue.length() : prefix.length() + value.length() + suffix.length();
    }

    public String toString() {
        if (value == null) return emptyValue;
        return prefix + value.toString() + suffix;
    }
}
