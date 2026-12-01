package com.betterloop.update;

/**
 * 版本号工具：支持 v1.2.3 / 1.2 / 1.2.3-beta.1 这类写法，只比较前 3 段数字。
 */
public final class Version {

    private Version() {
    }

    /**
     * 去掉前缀 v、去掉预发布后缀，返回最多 3 段数字。
     */
    public static int[] parse(String version) {
        int[] parts = new int[3];
        if (version == null) {
            return parts;
        }
        String cleaned = version.trim();
        if (cleaned.startsWith("v") || cleaned.startsWith("V")) {
            cleaned = cleaned.substring(1);
        }
        int cut = cleaned.length();
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (c == '-' || c == '+') {
                cut = i;
                break;
            }
        }
        cleaned = cleaned.substring(0, cut);
        String[] tokens = cleaned.split("\\.");
        for (int i = 0; i < parts.length && i < tokens.length; i++) {
            parts[i] = parseNumber(tokens[i]);
        }
        return parts;
    }

    private static int parseNumber(String token) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else {
                break;
            }
        }
        if (digits.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * a 比 b 新返回正数，相同返回 0，更旧返回负数。
     */
    public static int compare(String a, String b) {
        int[] left = parse(a);
        int[] right = parse(b);
        for (int i = 0; i < 3; i++) {
            if (left[i] != right[i]) {
                return Integer.compare(left[i], right[i]);
            }
        }
        return 0;
    }

    public static boolean isNewer(String candidate, String current) {
        return compare(candidate, current) > 0;
    }

    public static String normalize(String tag) {
        if (tag == null) {
            return "";
        }
        String trimmed = tag.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed;
    }
}
