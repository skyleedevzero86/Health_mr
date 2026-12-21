package com.sleekydz86.domain.user.repository;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;


public interface UserRepository extends JpaRepository<UserEntity, Long> {

    @Query("SELECT u FROM User u WHERE u.loginId.value = :loginId")
    Optional<UserEntity> findByLoginId(@Param("loginId") String loginId);

    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.loginId.value = :loginId")
    boolean existsByLoginId(@Param("loginId") String loginId);

    @Query("SELECT u FROM User u WHERE u.email.value = :email")
    Optional<UserEntity> findByEmail(@Param("email") String email);

    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.email.value = :email")
    boolean existsByEmail(@Param("email") String email);

    boolean existsByEmployeeNo(String employeeNo);

    boolean existsByInttCdAndEmployeeNo(String inttCd, String employeeNo);

    Optional<UserEntity> findByInttCdAndEmployeeNo(String inttCd, String employeeNo);

    List<UserEntity> findAllByRole(RoleType role);

    List<UserEntity> findAllByAccountStatus(AccountStatus accountStatus);

    Page<UserEntity> findAllByRole(RoleType role, Pageable pageable);

    List<UserEntity> findByRoleIn(List<RoleType> roles);

    @Query("SELECT u FROM User u WHERE u.department.id = :departmentId")
    List<UserEntity> findByDepartmentId(@Param("departmentId") Long departmentId);

    @Query("SELECT u FROM User u ORDER BY u.createdDate DESC")
    List<UserEntity> findAllByOrderByRegisterDateDesc();

    @Query("SELECT u FROM User u WHERE u.name LIKE %:name%")
    List<UserEntity> findByNameContaining(@Param("name") String name);

    @Query("SELECT u FROM User u JOIN FETCH u.department d WHERE u.accountStatus = com.sleekydz86.domain.user.type.AccountStatus.ACTIVE "
            + "AND EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode) "
            + "ORDER BY d.name, u.name")
    List<UserEntity> findActiveWithDepartmentByInstitution(@Param("institutionCode") String institutionCode);

    @Query("SELECT u FROM User u LEFT JOIN FETCH u.department WHERE u.accountStatus = com.sleekydz86.domain.user.type.AccountStatus.ACTIVE "
            + "AND EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode) "
            + "ORDER BY u.name")
    List<UserEntity> findActiveByInstitution(@Param("institutionCode") String institutionCode);

    @Query("SELECT COUNT(u) FROM User u WHERE u.department.id = :departmentId")
    Long countByDepartmentId(@Param("departmentId") Long departmentId);
}
