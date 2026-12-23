alter table billing_statements alter column meter_period drop not null;
alter table billing_statements add column closing_utilities boolean not null default false;

alter table rental_renewals add column agreed_deposit numeric(14,2) check (agreed_deposit >= 0);
alter table rental_deposits add column top_up numeric(14,2) not null default 0 check (top_up >= 0);
alter table rental_deposits drop constraint rental_deposits_check,
  add constraint ck_deposit_funded_balance check (
    (paid_at is null and top_up = 0 and refunded = 0 and deducted = 0)
    or (paid_at is not null and refunded + deducted <= amount + top_up)
  );
