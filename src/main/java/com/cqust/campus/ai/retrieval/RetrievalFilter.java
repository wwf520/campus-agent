package com.cqust.campus.ai.retrieval;

/** 元数据预过滤条件（P1-08）：空白字段表示该维度不限制。 */
public record RetrievalFilter(
        String academicYear,
        String educationLevel,
        String college,
        String applicableObject) {

    public static final RetrievalFilter EMPTY = new RetrievalFilter(null, null, null, null);

    public boolean isEmpty() {
        return !hasText(academicYear) && !hasText(educationLevel)
                && !hasText(college) && !hasText(applicableObject);
    }

    public boolean hasStructural() {
        return hasText(academicYear) || hasText(educationLevel) || hasText(college);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
