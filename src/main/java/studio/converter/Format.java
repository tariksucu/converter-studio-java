package studio.converter;

import java.util.List;
import java.util.Map;

/** A format the API reads, and the formats it converts it to right now. */
public final class Format {
  private final String id;
  private final String name;
  private final String category;
  private final List<String> extensions;
  private final List<String> targets;
  private final Map<String, Object> raw;

  private Format(Map<String, Object> body) {
    String id = Values.string(body, "id");
    String name = Values.string(body, "name");
    String category = Values.string(body, "category");
    this.id = id != null ? id : "";
    this.name = name != null ? name : this.id;
    this.category = category != null ? category : "";
    this.extensions = Values.strings(body, "extensions");
    this.targets = Values.strings(body, "to");
    this.raw = body;
  }

  static Format fromApi(Map<String, Object> body) {
    return new Format(body);
  }

  /**
   * The format's id, as the API takes it in {@code to}.
   *
   * @return an id such as {@code "heic"}
   */
  public String id() {
    return id;
  }

  /**
   * The format's name for people.
   *
   * @return a name such as {@code "HEIC"}
   */
  public String name() {
    return name;
  }

  /**
   * The kind of file.
   *
   * @return a category such as {@code "image"}, {@code "video"} or {@code "document"}
   */
  public String category() {
    return category;
  }

  /**
   * The file name extensions of this format.
   *
   * @return an unmodifiable list such as {@code [heic, heif]}
   */
  public List<String> extensions() {
    return extensions;
  }

  /**
   * The formats it converts to, the most popular first.
   *
   * @return an unmodifiable list of format ids
   */
  public List<String> targets() {
    return targets;
  }

  /**
   * The JSON object this format was read from.
   *
   * @return an unmodifiable map of the API's fields
   */
  public Map<String, Object> raw() {
    return raw;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Format && raw.equals(((Format) other).raw);
  }

  @Override
  public int hashCode() {
    return raw.hashCode();
  }

  @Override
  public String toString() {
    return "Format[id=" + id + ", targets=" + targets + "]";
  }
}
