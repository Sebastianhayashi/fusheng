package tw.colin.shengjing;

import java.text.Collator;

/** Orders names the way people number them: "2" before "10". No Android classes, so the JVM tests can run it. */
final class NaturalOrder {
    private NaturalOrder() {}

    static int compare(Collator col, String a, String b) {
        int i = 0, j = 0, zeros = 0;
        while (i < a.length() && j < b.length()) {
            boolean da = digit(a.charAt(i)), db = digit(b.charAt(j));
            if (da != db) return da ? -1 : 1;
            int i1 = end(a, i, da), j1 = end(b, j, db);
            if (da) {
                int x = i, y = j;
                while (x < i1 - 1 && a.charAt(x) == '0') x++;
                while (y < j1 - 1 && b.charAt(y) == '0') y++;
                int r = (i1 - x) - (j1 - y);                         // more digits: a larger number
                for (; r == 0 && x < i1; x++, y++) r = a.charAt(x) - b.charAt(y);
                if (r != 0) return r;
                if (zeros == 0) zeros = (i1 - i) - (j1 - j);         // "1" before "01" when nothing else differs
            } else {
                int r = col.compare(a.substring(i, i1), b.substring(j, j1));
                if (r != 0) return r;
            }
            i = i1;
            j = j1;
        }
        int rest = (a.length() - i) - (b.length() - j);
        return rest != 0 ? rest : zeros;
    }

    /** File names: the part before the extension decides, so "song" comes before "song 2". */
    static int files(Collator col, String a, String b) {
        int r = compare(col, stem(a), stem(b));
        return r != 0 ? r : a.compareTo(b);
    }

    static String stem(String f) {
        int dot = f.lastIndexOf('.');
        return dot > 0 && f.length() - dot <= 6 ? f.substring(0, dot) : f;
    }

    /** What the scroll handle shows for a name: its first letter, or the whole number it starts with. */
    static String mark(String s) {
        s = s.trim();
        if (s.isEmpty()) return "";
        if (digit(s.charAt(0))) {
            int e = end(s, 0, true), x = 0;
            while (x < e - 1 && s.charAt(x) == '0') x++;
            return e - x <= 4 ? s.substring(x, e) : s.substring(x, x + 1);
        }
        return new String(Character.toChars(s.codePointAt(0))).toUpperCase(java.util.Locale.ROOT);
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    private static int end(String s, int i, boolean digits) {
        while (i < s.length() && digit(s.charAt(i)) == digits) i++;
        return i;
    }
}
