package com.sleekydz86.domain.user.service;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class UserMembershipQuery {

    private final UserRepository userRepository;
    private final UserInstitutionRepository userInstitutionRepository;

    public Optional<UserEntity> findById(Long userId) {
        return userRepository.findById(userId);
    }

    public List<UserEntity> findAllById(List<Long> userIds) {
        return userRepository.findAllById(userIds);
    }

    public List<UserEntity> findActiveByInstitution(String institutionCode) {
        return userRepository.findActiveByInstitution(institutionCode);
    }

    public List<UserInstitution> findByUserId(Long userId) {
        return userInstitutionRepository.findByUserId(userId);
    }

    public Optional<UserInstitution> findByUserIdAndInstitutionCode(Long userId, String institutionCode) {
        return userInstitutionRepository.findByUserIdAndInstitutionCode(userId, institutionCode);
    }
}
