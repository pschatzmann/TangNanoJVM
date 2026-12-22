package java.lang;

import java.io.IOException;

/**
 * An object to which characters can be appended, such as a StringBuilder or a writer.
 */
public interface Appendable {
    Appendable append(CharSequence csq) throws IOException;

    Appendable append(CharSequence csq, int start, int end) throws IOException;

    Appendable append(char c) throws IOException;
}
