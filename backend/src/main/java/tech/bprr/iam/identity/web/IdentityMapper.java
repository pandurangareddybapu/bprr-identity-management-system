package tech.bprr.iam.identity.web;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import tech.bprr.iam.identity.internal.Identity;
import tech.bprr.iam.identity.internal.IdentityIdentifier;
import tech.bprr.iam.identity.internal.IdentityRelationship;
import tech.bprr.iam.identity.web.IdentityDtos.IdentifierResponse;
import tech.bprr.iam.identity.web.IdentityDtos.IdentityResponse;
import tech.bprr.iam.identity.web.IdentityDtos.RelationshipResponse;

@Mapper
interface IdentityMapper {

    @Mapping(target = "accountLinked", expression = "java(identity.getExternalSubject() != null)")
    IdentityResponse toResponse(Identity identity);

    IdentifierResponse toResponse(IdentityIdentifier identifier);

    RelationshipResponse toResponse(IdentityRelationship relationship);
}
