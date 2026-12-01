package com.ruoyi.system.timetable;

import java.math.BigInteger;
import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import com.ruoyi.system.domain.EduClassroom;

/** 按教室名称中的楼层和编号自然升序，名称相同时以编码和主键稳定排序。 */
final class TimetableRoomOrder {
    private static final Pattern PARTS = Pattern.compile("[0-9]+|[^0-9]+");
    private TimetableRoomOrder() {}

    static Comparator<EduClassroom> comparator() {
        Collator collator = Collator.getInstance(Locale.CHINA);
        Comparator<String> natural = (a, b) -> compare(a, b, collator);
        return Comparator.comparing(TimetableRoomOrder::name, natural)
            .thenComparing(r -> Objects.toString(r.getSheetCode(), ""), natural)
            .thenComparing(r -> r.getClassroomId(), Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private static String name(EduClassroom room) {
        String value = Objects.toString(room.getClassroomName(), "").trim();
        return value.isEmpty() ? Objects.toString(room.getSheetCode(), "").trim() : value;
    }

    private static int compare(String a, String b, Collator collator) {
        var left = PARTS.matcher(a);
        var right = PARTS.matcher(b);
        while (true) {
            boolean hasLeft = left.find(), hasRight = right.find();
            if (!hasLeft || !hasRight) return Boolean.compare(hasLeft, hasRight);
            String x = left.group(), y = right.group();
            int order = Character.isDigit(x.charAt(0)) && Character.isDigit(y.charAt(0))
                ? new BigInteger(x).compareTo(new BigInteger(y)) : collator.compare(x, y);
            if (order != 0) return order;
        }
    }
}
