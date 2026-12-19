package tech.bprr.iam.federation.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface IdpRepository extends JpaRepository<IdentityProviderConfig, UUID> {

    boolean existsByAlias(String alias);

    List<IdentityProviderConfig> findByEnabledTrue();

    Optional<IdentityProviderConfig> findByAlias(String alias);
}

interface DirectoryRepository extends JpaRepository<DirectoryConnection, UUID> {

    boolean existsByName(String name);
}
