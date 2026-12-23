alter table owner_plans
  add column term_price numeric(14,2) check (term_price > 0),
  add column term_days integer check (term_days > 0);

-- Use the last applied subscription, never today's offer or a discounted payment.
update owner_plans p
set (term_price, term_days) = (
  select s.list_price, s.days
  from service_orders s
  where s.owner_id = p.owner_id and s.product = p.product
    and s.room_id is null and s.state = 'PAID' and s.processed_at is not null
  order by s.processed_at desc, s.id desc
  limit 1
);

-- Abort transactionally if a legacy plan has no matching payment.
alter table owner_plans
  alter column term_price set not null,
  alter column term_days set not null;
