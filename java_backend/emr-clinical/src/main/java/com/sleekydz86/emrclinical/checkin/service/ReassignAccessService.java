package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.ReassignAccessResponse;
import com.sleekydz86.emrclinical.checkin.repository.CheckInReassignGrantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReassignAccessService {

    private final UserRepository userRepository;
    private final UserMembershipQuery membershipQuery;
    private final CheckInReassignGrantRepository grantRepository;

    @Transactional(readOnly = true)
    public List<ReassignAccessResponse> findAdmins() {
        return userRepository.findAllByRole(RoleType.ADMIN).stream()
                .map(this::toResponse)
                .toList();
    }

    private ReassignAccessResponse toResponse(UserEntity user) {
        Set<String> granted = grantRepository.findByUserIdAndActiveMarker(user.getId(), 1).stream()
                .map(grant -> grant.getInttCd())
                .collect(Collectors.toSet());
        List<ReassignAccessResponse.Membership> institutions = membershipQuery.findByUserId(user.getId()).stream()
                .map(membership -> new ReassignAccessResponse.Membership(
                        membership.getInstitutionCode(),
                        membership.getInstitution().getInstitutionName(),
                        granted.contains(membership.getInstitutionCode())))
                .toList();
        return new ReassignAccessResponse(user.getId(), user.getName(), user.getLoginIdValue(),
                String.valueOf(user.getAccountStatus()), institutions);
    }
}
