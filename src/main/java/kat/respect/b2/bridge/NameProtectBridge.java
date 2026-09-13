package kat.respect.b2.bridge;

import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

public final class NameProtectBridge {

    public interface Hook {
        boolean isEnabled();

        String getTarget();

        String getReplacement();
    }

    private static volatile Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    public static void unregister(Hook h) {
        if (hook == h) hook = null;
    }

    public static Hook get() {
        return hook;
    }

    public static FormattedCharSequence transformSequence(FormattedCharSequence sequence) {
        Hook h = hook;
        if (h == null || !h.isEnabled() || sequence == null) return sequence;

        String target = h.getTarget();
        String replacement = h.getReplacement();
        if (target == null || target.isEmpty() || replacement == null || replacement.isEmpty()) return sequence;

        return replaceSequence(sequence, target, replacement);
    }

    public static String transformString(String text) {
        Hook h = hook;
        if (h == null || !h.isEnabled() || text == null || text.isEmpty()) return text;

        String target = h.getTarget();
        String replacement = h.getReplacement();
        if (target == null || target.isEmpty() || replacement == null || replacement.isEmpty()) return text;
        if (indexOfIgnoreCase(text, target, 0) < 0) return text;

        return replaceIgnoreCase(text, target, replacement);
    }

    private static FormattedCharSequence replaceSequence(FormattedCharSequence sequence, String target, String replacement) {
        List<Style> styles = new ArrayList<>();
        List<Integer> codepoints = new ArrayList<>();
        StringBuilder plain = new StringBuilder();

        sequence.accept((index, style, codepoint) -> {
            styles.add(style);
            codepoints.add(codepoint);
            plain.appendCodePoint(codepoint);
            return true;
        });

        String text = plain.toString();
        if (indexOfIgnoreCase(text, target, 0) < 0) return sequence;

        int[] charToCodepoint = new int[text.length() + 1];
        int codepointIndex = 0;
        int charIndex = 0;
        while (charIndex < text.length()) {
            charToCodepoint[charIndex] = codepointIndex;
            int cp = text.codePointAt(charIndex);
            charIndex += Character.charCount(cp);
            codepointIndex++;
        }
        charToCodepoint[text.length()] = codepointIndex;

        List<int[]> matches = new ArrayList<>();
        int at = 0;
        while ((at = indexOfIgnoreCase(text, target, at)) >= 0) {
            matches.add(new int[] { at, target.length() });
            at += target.length();
        }

        List<Integer> outCodepoints = new ArrayList<>(codepoints.size() + 8);
        List<Style> outStyles = new ArrayList<>(styles.size() + 8);

        int i = 0;
        while (i < text.length()) {
            int[] match = matchAt(matches, i);
            if (match != null) {
                Style style = styleAt(styles, charToCodepoint[i]);
                replacement.codePoints().forEach(cp -> {
                    outCodepoints.add(cp);
                    outStyles.add(style);
                });
                i += match[1];
            } else {
                int cp = text.codePointAt(i);
                outCodepoints.add(cp);
                outStyles.add(styleAt(styles, charToCodepoint[i]));
                i += Character.charCount(cp);
            }
        }

        return sink -> {
            int index = 0;
            for (int k = 0; k < outCodepoints.size(); k++) {
                if (!sink.accept(index++, outStyles.get(k), outCodepoints.get(k))) {
                    return false;
                }
            }
            return true;
        };
    }

    private static Style styleAt(List<Style> styles, int index) {
        if (styles.isEmpty()) return Style.EMPTY;
        int clamped = Math.max(0, Math.min(index, styles.size() - 1));
        return styles.get(clamped);
    }

    private static int[] matchAt(List<int[]> matches, int index) {
        for (int[] match : matches) {
            if (match[0] == index) return match;
        }
        return null;
    }

    private static int indexOfIgnoreCase(String text, String target, int from) {
        int max = text.length() - target.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            if (text.regionMatches(true, i, target, 0, target.length())) return i;
        }
        return -1;
    }

    private static String replaceIgnoreCase(String text, String target, String replacement) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        int i = 0;
        while (i < text.length()) {
            if (text.regionMatches(true, i, target, 0, target.length())) {
                sb.append(replacement);
                i += target.length();
            } else {
                sb.append(text.charAt(i));
                i++;
            }
        }
        return sb.toString();
    }

    private NameProtectBridge() {
    }
}
