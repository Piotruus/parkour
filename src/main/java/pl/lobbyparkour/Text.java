package pl.lobbyparkour;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

public final class Text {
    private static final LegacyComponentSerializer AMP =
            LegacyComponentSerializer.builder().character('&').hexColors().build();
    private static final LegacyComponentSerializer SECTION =
            LegacyComponentSerializer.builder().character('\u00A7').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private Text() {}

    public static Component component(String s) {
        return AMP.deserialize(s == null ? "" : s);
    }

    /** Dla itemow: bez domyslnej kursywy. */
    public static Component item(String s) {
        return component(s).decoration(TextDecoration.ITALIC, false);
    }

    /** Zamienia &-kody na kody paragrafowe (do zwracania z PlaceholderAPI). */
    public static String section(String s) {
        return SECTION.serialize(component(s));
    }
}
