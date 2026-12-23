alter table rental_contract_signatures
  add column signer_name varchar(120),
  add column signer_email varchar(254);

update rental_contract_signatures s
set signer_name = a.full_name,
    signer_email = a.email
from accounts a
where a.id = s.signer_account_id;

alter table rental_contract_signatures
  alter column signer_name set not null,
  alter column signer_email set not null,
  alter column content_sha256 type varchar(64)
    using rtrim(content_sha256)::varchar(64);

alter table rental_contract_versions
  alter column content_sha256 type varchar(64)
    using rtrim(content_sha256)::varchar(64);

create or replace function reject_contract_audit_mutation() returns trigger
language plpgsql as $$
begin
  raise exception 'Contract versions and signature events are immutable';
  return old;
end;
$$;
