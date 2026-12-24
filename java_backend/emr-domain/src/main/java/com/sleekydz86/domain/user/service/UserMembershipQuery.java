package com.sleekydz86.domain.user.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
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

    public void lockMembership(Long userId, String institutionCode) {
        userInstitutionRepository.lockMembership(userId, institutionCode);
    }

    public Optional<RoleType> lockActiveRole(Long userId) {
        return userRepository.lockActiveRole(userId).map(RoleType::valueOf);
    }

    public UserEntity requireMember(Long userId) {
        String institution = TenantContext.requireTenantId();
        return userInstitutionRepository.findByUserIdAndInstitutionCode(userId, institution)
                .flatMap(membership -> userRepository.findById(userId))
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다. ID: " + userId));
    }

    public UserEntity requireActor(Long userId) {
        TenantContext.requireTenantId();
        if (TenantContext.isAdmin()) {
            Optional<UserEntity> admin = userRepository.findById(userId).filter(UserEntity::isAdmin);
            if (admin.isPresent()) {
                return admin.get();
            }
        }
        return requireMember(userId);
    }
}
