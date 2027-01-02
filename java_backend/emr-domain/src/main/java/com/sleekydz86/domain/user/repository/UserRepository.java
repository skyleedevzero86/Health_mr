package com.sleekydz86.domain.user.repository;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.AccountStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;


public interface UserRepository extends JpaRepository<UserEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :userId")
    Optional<UserEntity> findWithLockById(@Param("userId") Long userId);

    @Query("SELECT u.id FROM User u WHERE u.role = com.sleekydz86.domain.user.type.RoleType.ADMIN ORDER BY u.id")
    List<Long> findAdminIds();

    @Query(value = "SELECT u.id FROM `user` u WHERE u.id = :userId AND u.role = 'ADMIN' AND u.account_status = 'ACTIVE' FOR UPDATE",
            nativeQuery = true)
    Optional<Long> lockActiveAdmin(@Param("userId") Long userId);

    @Query(value = "SELECT u.role FROM `user` u WHERE u.id = :userId AND u.account_status = 'ACTIVE' FOR SHARE", nativeQuery = true)
    Optional<String> lockActiveRole(@Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT u FROM User u WHERE u.id = :userId AND u.accountStatus = com.sleekydz86.domain.user.type.AccountStatus.ACTIVE")
    Optional<UserEntity> findActiveForShare(@Param("userId") Long userId);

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

    @Query("SELECT u FROM User u WHERE u.role IN :roles "
            + "AND EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode)")
    List<UserEntity> findMembersByRoleIn(@Param("roles") List<RoleType> roles,
            @Param("institutionCode") String institutionCode);

    @Query("SELECT u FROM User u WHERE u.id = :userId "
            + "AND EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode)")
    Optional<UserEntity> findMemberById(@Param("userId") Long userId, @Param("institutionCode") String institutionCode);

    @Query(value = "SELECT u FROM User u WHERE (:includeAdmins = true AND u.role = com.sleekydz86.domain.user.type.RoleType.ADMIN) "
            + "OR (u.role <> com.sleekydz86.domain.user.type.RoleType.ADMIN AND (u.inttCd = :institutionCode "
            + "OR EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode)))",
            countQuery = "SELECT COUNT(u) FROM User u WHERE (:includeAdmins = true AND u.role = com.sleekydz86.domain.user.type.RoleType.ADMIN) "
            + "OR (u.role <> com.sleekydz86.domain.user.type.RoleType.ADMIN AND (u.inttCd = :institutionCode "
            + "OR EXISTS (SELECT 1 FROM UserInstitution ui WHERE ui.user = u AND ui.institution.institutionCode = :institutionCode)))")
    Page<UserEntity> findManageable(@Param("institutionCode") String institutionCode,
            @Param("includeAdmins") boolean includeAdmins, Pageable pageable);

    List<UserEntity> findAllByAccountStatusAndInttCd(AccountStatus accountStatus, String inttCd);
}
