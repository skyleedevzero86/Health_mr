package com.sleekydz86.domain.user.service;

import com.sleekydz86.core.file.document.print.StaffNameFinder;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class StaffNameFinderImpl implements StaffNameFinder {

    private final UserRepository userRepository;

    @Override
    public Optional<String> findName(Long userId) {
        return userRepository.findById(userId).map(UserEntity::getName);
    }
}
