package com.sleekydz86.domain.common.repository;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.entity.BaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.List;
import java.util.Optional;

@NoRepositoryBean
public interface BaseRepository<T, ID> extends JpaRepository<T, ID> {


    default Optional<T> findByIdAndDeletedFalse(ID id) {
        return findById(id).filter(entity -> {

            try {
                var deletedField = entity.getClass().getDeclaredField("deleted");
                deletedField.setAccessible(true);
                Boolean deleted = (Boolean) deletedField.get(entity);
                return deleted == null || !deleted;
            } catch (NoSuchFieldException | IllegalAccessException e) {

                return true;
            }
        });
    }
}
