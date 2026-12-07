alter table billing_statements
  add column rent_unit_price numeric(14,2),
  add column service_fee_unit_price numeric(14,2);

update billing_statements
set rent_unit_price = rent_amount,
    service_fee_unit_price = service_fee_amount
where status = 'ISSUED';

alter table billing_statements
  add constraint ck_billing_statement_rate_snapshots check (
    (status = 'DRAFT'
      and rent_unit_price is null
      and service_fee_unit_price is null)
    or
    (status = 'ISSUED'
      and rent_unit_price is not null and rent_unit_price >= 0
      and rent_amount is not null and rent_amount = rent_unit_price
      and service_fee_unit_price is not null and service_fee_unit_price >= 0
      and service_fee_amount is not null and service_fee_amount = service_fee_unit_price)
  );
