package com.sleekydz86.core.ai;

import java.util.Collection;
import java.util.regex.Pattern;

public class AiPromptMasker {

    private static final Pattern RESIDENT_NUMBER = Pattern.compile("\\d{6}\\s?-?\\s?[1-8]\\d{6}");
    private static final Pattern MOBILE_PHONE = Pattern.compile("01[016789][-\\s]?\\d{3,4}[-\\s]?\\d{4}");
    private static final Pattern LANDLINE_PHONE = Pattern.compile("0\\d{1,2}[-\\s]\\d{3,4}[-\\s]\\d{4}");
    private static final Pattern PASSPORT = Pattern.compile("\\b[A-Z]\\d{8}\\b");
    private static final Pattern INTERNATIONAL_MOBILE = Pattern.compile("\\+82[-\\s]?0?1[016789][-\\s]?\\d{3,4}[-\\s]?\\d{4}");
    private static final Pattern PLAIN_LANDLINE = Pattern.compile("(?<!\\d)0(2|[3-6][1-5])\\d{7,8}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");

    public boolean containsPersonalData(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return RESIDENT_NUMBER.matcher(text).find()
                || MOBILE_PHONE.matcher(text).find()
                || LANDLINE_PHONE.matcher(text).find()
                || PASSPORT.matcher(text).find()
                || INTERNATIONAL_MOBILE.matcher(text).find()
                || PLAIN_LANDLINE.matcher(text).find()
                || EMAIL.matcher(text).find();
    }

    public String mask(String text) {
        return mask(text, java.util.List.of());
    }

    public String mask(String text, Collection<String> knownTerms) {
        if (text == null) {
            return "";
        }
        String masked = RESIDENT_NUMBER.matcher(text).replaceAll("[주민번호]");
        masked = MOBILE_PHONE.matcher(masked).replaceAll("[연락처]");
        masked = LANDLINE_PHONE.matcher(masked).replaceAll("[연락처]");
        masked = PASSPORT.matcher(masked).replaceAll("[여권번호]");
        masked = EMAIL.matcher(masked).replaceAll("[이메일]");
        for (String term : knownTerms) {
            if (term != null && !term.isBlank()) {
                masked = masked.replace(term, "[환자정보]");
            }
        }
        return masked;
    }
}
