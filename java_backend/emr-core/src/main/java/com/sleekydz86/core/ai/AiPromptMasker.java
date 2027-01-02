package com.sleekydz86.core.ai;

import com.sleekydz86.core.security.masking.util.PersonalDataMasker;

import java.util.Collection;

public class AiPromptMasker extends PersonalDataMasker {

    public String mask(String text, Collection<String> knownTerms) {
        String masked = mask(text);
        for (String term : knownTerms) {
            if (term != null && !term.isBlank()) {
                masked = masked.replace(term, "[환자정보]");
            }
        }
        return masked;
    }
}
