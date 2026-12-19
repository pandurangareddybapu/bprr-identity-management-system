package tech.bprr.iam.provisioning.connector;

import com.unboundid.ldap.sdk.Attribute;
import com.unboundid.ldap.sdk.DN;
import com.unboundid.ldap.sdk.Filter;
import com.unboundid.ldap.sdk.LDAPConnectionPool;
import com.unboundid.ldap.sdk.LDAPException;
import com.unboundid.ldap.sdk.Modification;
import com.unboundid.ldap.sdk.ModificationType;
import com.unboundid.ldap.sdk.RDN;
import com.unboundid.ldap.sdk.ResultCode;
import com.unboundid.ldap.sdk.SearchRequest;
import com.unboundid.ldap.sdk.SearchResult;
import com.unboundid.ldap.sdk.SearchResultEntry;
import com.unboundid.ldap.sdk.SearchScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * LDAP v3 connector (OpenLDAP, FreeIPA/389-DS). Accounts are entries under {@code usersDn} named by
 * {@code rdnAttribute}; groups are DNs (entitlement external keys) whose {@code memberAttribute} lists member
 * DNs. Disabling uses the configured strategy: FreeIPA {@code nsAccountLock}, or moving no attributes and
 * relying on group removal for directories without an account-lock attribute.
 */
public class LdapTargetConnector implements TargetConnector {

    public record Settings(String usersDn, String rdnAttribute, List<String> objectClasses, String memberAttribute,
                           String disableAttribute, String disableValue, String enableValue) {
    }

    private final LDAPConnectionPool pool;
    private final Settings s;

    public LdapTargetConnector(LDAPConnectionPool pool, Settings settings) {
        this.pool = pool;
        this.s = settings;
    }

    @Override
    public Optional<TargetAccount> findByUserName(String userName) {
        try {
            SearchResult r = pool.search(new SearchRequest(s.usersDn(), SearchScope.ONE,
                    Filter.createEqualityFilter(s.rdnAttribute(), userName), s.rdnAttribute(), disableAttr()));
            return r.getSearchEntries().stream().findFirst().map(this::toAccount);
        } catch (LDAPException e) {
            throw classify(e);
        }
    }

    @Override
    public String create(Map<String, Object> attributes, boolean active) {
        String rdnValue = String.valueOf(attributes.get(s.rdnAttribute()));
        if (rdnValue == null || rdnValue.equals("null")) {
            throw new ConnectorException("Mapping must provide the RDN attribute " + s.rdnAttribute(), false);
        }
        String dn = new DN(new RDN(s.rdnAttribute(), rdnValue), parse(s.usersDn())).toString();
        List<Attribute> attrs = new ArrayList<>();
        attrs.add(new Attribute("objectClass", s.objectClasses()));
        attributes.forEach((k, v) -> {
            if (v != null && !String.valueOf(v).isBlank()) {
                attrs.add(new Attribute(k, String.valueOf(v)));
            }
        });
        if (!active && s.disableAttribute() != null) {
            attrs.add(new Attribute(s.disableAttribute(), s.disableValue()));
        }
        try {
            pool.add(dn, attrs);
        } catch (LDAPException e) {
            if (e.getResultCode() != ResultCode.ENTRY_ALREADY_EXISTS) {
                throw classify(e);
            }
        }
        return dn;
    }

    @Override
    public void update(String externalId, Map<String, Object> attributes) {
        List<Modification> mods = new ArrayList<>();
        attributes.forEach((k, v) -> {
            if (k.equalsIgnoreCase(s.rdnAttribute())) {
                return;
            }
            mods.add(v == null || String.valueOf(v).isBlank() ? new Modification(ModificationType.REPLACE, k)
                    : new Modification(ModificationType.REPLACE, k, String.valueOf(v)));
        });
        modify(externalId, mods);
    }

    @Override
    public void setActive(String externalId, boolean active) {
        if (s.disableAttribute() == null) {
            return; // directory has no account-lock attribute; access is removed via group membership
        }
        modify(externalId, List.of(active
                ? (s.enableValue() == null ? new Modification(ModificationType.REPLACE, s.disableAttribute())
                : new Modification(ModificationType.REPLACE, s.disableAttribute(), s.enableValue()))
                : new Modification(ModificationType.REPLACE, s.disableAttribute(), s.disableValue())));
    }

    @Override
    public void delete(String externalId) {
        try {
            pool.delete(externalId);
        } catch (LDAPException e) {
            if (e.getResultCode() != ResultCode.NO_SUCH_OBJECT) {
                throw classify(e);
            }
        }
    }

    @Override
    public void addToGroup(String externalId, String groupKey) {
        try {
            pool.modify(groupKey, new Modification(ModificationType.ADD, s.memberAttribute(), externalId));
        } catch (LDAPException e) {
            if (e.getResultCode() != ResultCode.ATTRIBUTE_OR_VALUE_EXISTS) {
                throw classify(e);
            }
        }
    }

    @Override
    public void removeFromGroup(String externalId, String groupKey) {
        try {
            pool.modify(groupKey, new Modification(ModificationType.DELETE, s.memberAttribute(), externalId));
        } catch (LDAPException e) {
            if (e.getResultCode() != ResultCode.NO_SUCH_ATTRIBUTE && e.getResultCode() != ResultCode.NO_SUCH_OBJECT) {
                throw classify(e);
            }
        }
    }

    @Override
    public List<TargetAccount> listAccounts(int max) {
        try {
            SearchRequest req = new SearchRequest(s.usersDn(), SearchScope.ONE, Filter.createPresenceFilter(
                    s.rdnAttribute()), s.rdnAttribute(), disableAttr());
            req.setSizeLimit(max);
            return pool.search(req).getSearchEntries().stream().map(this::toAccount).toList();
        } catch (LDAPException e) {
            if (e.getResultCode() == ResultCode.SIZE_LIMIT_EXCEEDED && e instanceof com.unboundid.ldap.sdk.LDAPSearchException se) {
                return se.getSearchEntries().stream().map(this::toAccount).toList();
            }
            throw classify(e);
        }
    }

    @Override
    public void testConnection() {
        try {
            pool.getEntry(s.usersDn(), "1.1");
        } catch (LDAPException e) {
            throw classify(e);
        }
    }

    private void modify(String dn, List<Modification> mods) {
        if (mods.isEmpty()) {
            return;
        }
        try {
            pool.modify(dn, mods);
        } catch (LDAPException e) {
            throw classify(e);
        }
    }

    private String disableAttr() {
        return s.disableAttribute() == null ? "1.1" : s.disableAttribute();
    }

    private TargetAccount toAccount(SearchResultEntry e) {
        boolean active = s.disableAttribute() == null
                || !s.disableValue().equalsIgnoreCase(String.valueOf(e.getAttributeValue(s.disableAttribute())));
        return new TargetAccount(e.getDN(), e.getAttributeValue(s.rdnAttribute()), active);
    }

    private static DN parse(String dn) {
        try {
            return new DN(dn);
        } catch (LDAPException e) {
            throw new ConnectorException("Invalid DN " + dn, false, e);
        }
    }

    private static ConnectorException classify(LDAPException e) {
        ResultCode rc = e.getResultCode();
        boolean retryable = rc == ResultCode.SERVER_DOWN || rc == ResultCode.CONNECT_ERROR || rc == ResultCode.TIMEOUT
                || rc == ResultCode.BUSY || rc == ResultCode.UNAVAILABLE || rc == ResultCode.UNWILLING_TO_PERFORM;
        return new ConnectorException("LDAP " + rc.getName() + ": " + e.getDiagnosticMessage(), retryable, e);
    }
}
