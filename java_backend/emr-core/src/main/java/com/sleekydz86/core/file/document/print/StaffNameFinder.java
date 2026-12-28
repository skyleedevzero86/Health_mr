package com.sleekydz86.core.file.document.print;

import java.util.Optional;

public interface StaffNameFinder {

    Optional<String> findName(Long userId);
}
