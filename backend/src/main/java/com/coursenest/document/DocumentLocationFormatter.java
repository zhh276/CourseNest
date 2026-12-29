package com.coursenest.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 将段落、页码和表格位置压缩为便于展示的引用位置。
 */
public final class DocumentLocationFormatter {

    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页$");
    private static final Pattern PARAGRAPH = Pattern.compile("^第\\s*(\\d+)\\s*段$");

    private DocumentLocationFormatter() {
    }

    public static String compact(String rawLocation) {
        if (rawLocation == null || rawLocation.isBlank()) {
            return "";
        }
        List<String> labels = new ArrayList<>(
                new LinkedHashSet<>(
                        Arrays.stream(rawLocation.split("[；;]"))
                                .map(String::trim)
                                .filter(value -> !value.isEmpty())
                                .toList()
                )
        );
        if (labels.isEmpty()) {
            return "";
        }
        if (labels.size() == 1) {
            return labels.getFirst();
        }

        String pageRange = compactRange(labels, PAGE, "页");
        if (pageRange != null) {
            return pageRange;
        }
        String paragraphRange = compactRange(labels, PARAGRAPH, "段");
        if (paragraphRange != null) {
            return paragraphRange;
        }
        if (labels.size() <= 3) {
            return String.join("；", labels);
        }
        return labels.getFirst() + " 等" + labels.size() + "处";
    }

    private static String compactRange(
            List<String> labels,
            Pattern pattern,
            String unit
    ) {
        List<Integer> numbers = new ArrayList<>(labels.size());
        for (String label : labels) {
            Matcher matcher = pattern.matcher(label);
            if (!matcher.matches()) {
                return null;
            }
            numbers.add(Integer.parseInt(matcher.group(1)));
        }
        numbers = numbers.stream().distinct().sorted().toList();

        List<String> ranges = new ArrayList<>();
        int start = numbers.getFirst();
        int end = start;
        for (int index = 1; index < numbers.size(); index++) {
            int current = numbers.get(index);
            if (current == end + 1) {
                end = current;
            } else {
                ranges.add(formatRange(start, end, unit));
                start = current;
                end = current;
            }
        }
        ranges.add(formatRange(start, end, unit));
        if (ranges.size() > 3) {
            return "第 " + numbers.getFirst() + "-" + numbers.getLast()
                    + " " + unit + "（" + numbers.size() + "处）";
        }
        return String.join("；", ranges);
    }

    private static String formatRange(int start, int end, String unit) {
        return start == end
                ? "第 " + start + " " + unit
                : "第 " + start + "-" + end + " " + unit;
    }
}
