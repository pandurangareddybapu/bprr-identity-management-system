# ADR-0006: Privileged access workflows, not a PAM product

Status: accepted

Decision: BPRR provides privileged identity identification, approved time-bound elevation, break-glass with MFA
and mandatory post-review, automatic session termination when elevation ends, SSH key governance and an
`AuthorizedKeysCommand`-compatible endpoint. It does not record sessions or vault/rotate target credentials.
A dedicated open-source PAM (to be selected after licence and feature evaluation) should integrate through the
privileged events and APIs.
