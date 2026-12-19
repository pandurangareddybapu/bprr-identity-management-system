package tech.bprr.iam.identity.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityEvents.IdentityMerged;
import tech.bprr.iam.identity.IdentityEvents.IdentityStatusChanged;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.Normalizer;

/**
 * Explainable duplicate detection (exact identifier matches are strong evidence; equal normalised names are weak
 * evidence) and a human-initiated merge that preserves the survivor's immutable id.
 */
@Service
@Transactional
public class DuplicateAndMergeService {

    public record DuplicateCandidate(UUID identityId, String displayName, String username, String confidence,
                                     List<String> evidence) {
    }

    private final IdentityRepository identities;
    private final IdentifierRepository identifiers;
    private final RelationshipRepository relationships;
    private final StatusHistory history;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    DuplicateAndMergeService(IdentityRepository identities, IdentifierRepository identifiers,
                             RelationshipRepository relationships, StatusHistory history, AuditLog audit,
                             ApplicationEventPublisher events) {
        this.identities = identities;
        this.identifiers = identifiers;
        this.relationships = relationships;
        this.history = history;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<DuplicateCandidate> findDuplicates(UUID identityId) {
        Identity subject = identities.findById(identityId).orElseThrow(() -> ApiException.notFound("Identity",
                identityId));
        Map<UUID, List<String>> evidence = new LinkedHashMap<>();
        Map<UUID, Boolean> strong = new LinkedHashMap<>();
        List<IdentityIdentifier> own = identifiers.findByIdentityIdOrderByCreatedAt(identityId);
        List<String> ownValues = new ArrayList<>(own.stream().map(IdentityIdentifier::getNormalizedValue).toList());
        // Same mailbox local part / phone in a different identifier type still counts as a weak signal.
        if (!ownValues.isEmpty()) {
            for (IdentityIdentifier other : identifiers.findByNormalizedValueInAndIdentityIdNot(ownValues, identityId)) {
                evidence.computeIfAbsent(other.getIdentityId(), k -> new ArrayList<>())
                        .add("Same " + other.getType().toLowerCase() + " value");
                strong.put(other.getIdentityId(), true);
            }
        }
        if (subject.getNormalizedName() != null && !subject.getNormalizedName().isBlank()) {
            for (Identity other : identities.findByNormalizedNameAndIdNot(subject.getNormalizedName(), identityId)) {
                evidence.computeIfAbsent(other.getId(), k -> new ArrayList<>()).add("Same normalised full name");
                strong.putIfAbsent(other.getId(), false);
            }
        }
        if (subject.getEmail() != null) {
            String local = subject.getEmail().substring(0, subject.getEmail().indexOf('@'));
            identities.findAll().stream()
                    .filter(o -> !o.getId().equals(identityId) && o.getEmail() != null
                            && o.getEmail().startsWith(local + "@")
                            && !o.getEmail().equals(subject.getEmail())
                            && Normalizer.text(String.valueOf(o.getFamilyName()))
                            .equals(Normalizer.text(String.valueOf(subject.getFamilyName()))))
                    .limit(20)
                    .forEach(o -> {
                        evidence.computeIfAbsent(o.getId(), k -> new ArrayList<>())
                                .add("Same email local part and family name on a different domain");
                        strong.putIfAbsent(o.getId(), false);
                    });
        }
        List<DuplicateCandidate> out = new ArrayList<>();
        identities.findByIdIn(evidence.keySet()).stream()
                .filter(o -> o.getStatus() != LifecycleStatus.MERGED)
                .forEach(o -> {
                    List<String> ev = evidence.get(o.getId());
                    String confidence = strong.get(o.getId()) ? "HIGH" : ev.size() > 1 ? "MEDIUM" : "LOW";
                    out.add(new DuplicateCandidate(o.getId(), o.getDisplayName(), o.getUsername(), confidence, ev));
                });
        out.sort((a, b) -> a.confidence().compareTo(b.confidence()));
        return out;
    }

    /** Merges {@code duplicateId} into {@code survivorId}; the duplicate becomes MERGED and read-only. */
    public void merge(UUID survivorId, UUID duplicateId, String reason) {
        if (survivorId.equals(duplicateId)) {
            throw ApiException.rule("invalid_merge", "Cannot merge an identity into itself");
        }
        Identity survivor = identities.findById(survivorId).orElseThrow(() -> ApiException.notFound("Identity",
                survivorId));
        Identity duplicate = identities.findById(duplicateId).orElseThrow(() -> ApiException.notFound("Identity",
                duplicateId));
        if (survivor.getStatus() == LifecycleStatus.MERGED || survivor.getStatus() == LifecycleStatus.TERMINATED) {
            throw ApiException.rule("invalid_merge", "Survivor must be a live identity");
        }
        if (duplicate.getStatus() == LifecycleStatus.MERGED) {
            throw ApiException.rule("invalid_merge", "Identity was already merged");
        }
        for (IdentityIdentifier id : identifiers.findByIdentityIdOrderByCreatedAt(duplicateId)) {
            id.reassignTo(survivorId);
        }
        for (IdentityRelationship r : relationships.findInvolving(duplicateId)) {
            r.repoint(duplicateId, survivorId);
            if (r.getFromIdentityId().equals(r.getToIdentityId())) {
                relationships.delete(r);
            }
        }
        LifecycleStatus previous = duplicate.getStatus();
        duplicate.markMerged(survivorId);
        history.append(duplicateId, previous, LifecycleStatus.MERGED, "merged into " + survivorId);
        audit.record(AuditEntry.of("identity.merged", "identity", duplicateId).subject(survivorId)
                .detail("survivorId", survivorId).detail("mergedId", duplicateId).reason(reason).build());
        events.publishEvent(new IdentityStatusChanged(duplicate.getTenantId(), duplicateId, previous,
                LifecycleStatus.MERGED, "merged"));
        events.publishEvent(new IdentityMerged(survivor.getTenantId(), survivorId, duplicateId));
    }
}
