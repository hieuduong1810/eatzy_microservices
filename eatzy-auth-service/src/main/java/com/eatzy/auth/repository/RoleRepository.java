package com.eatzy.auth.repository;

import com.eatzy.auth.domain.Role;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface RoleRepository extends JpaRepository<Role, Long>, JpaSpecificationExecutor<Role> {
    @org.springframework.data.jpa.repository.Query(
            "select distinct r from Role r left join fetch r.permissions where r.id = :id")
    java.util.Optional<Role> findWithPermissionsById(
            @org.springframework.data.repository.query.Param("id") Long id);

    Role findByName(String name);

    Role findByNameIgnoreCase(String name);

    boolean existsByName(String name);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
