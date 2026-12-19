package tech.bprr.iam.lifecycle.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface EmploymentRepository extends JpaRepository<Employment, UUID> {

    Optional<Employment> findByIdentityId(UUID identityId);

    Optional<Employment> findByEmployeeNumber(String employeeNumber);

    Page<Employment> findByStatus(Employment.Status status, Pageable pageable);

    @Query("select e from Employment e where e.status = 'PRE_HIRE' and e.startDate <= :today")
    List<Employment> findStartingBy(LocalDate today);

    @Query("select e from Employment e where e.status in ('ACTIVE','ON_LEAVE','PRE_HIRE') and e.endDate < :today")
    List<Employment> findEndedBefore(LocalDate today);

    @Query("select e from Employment e where e.status = 'ACTIVE' and e.endDate = :day")
    List<Employment> findEndingOn(LocalDate day);

    List<Employment> findByManagerIdentityId(UUID managerId);
}

interface BirthrightRuleRepository extends JpaRepository<BirthrightRule, UUID> {

    List<BirthrightRule> findByActiveTrue();

    boolean existsByName(String name);
}
