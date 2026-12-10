create table if not exists public.mp_qr_order_activations (
  order_id text primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);
alter table public.mp_qr_order_activations enable row level security;
revoke all on public.mp_qr_order_activations from anon, authenticated;
grant all on public.mp_qr_order_activations to service_role;

create table if not exists public.mp_qr_orders (
  external_reference uuid primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  request_id uuid not null,
  order_id text unique,
  amount numeric(10,2) not null default 9.99 check (amount = 9.99),
  qr_data text,
  status text not null default 'pending'
    check (status in ('pending','created','processed','failed','cancelled','expired')),
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (user_id, request_id)
);
alter table public.mp_qr_orders enable row level security;
revoke all on public.mp_qr_orders from anon, authenticated;
grant all on public.mp_qr_orders to service_role;
create index if not exists mp_qr_orders_user_created_idx
  on public.mp_qr_orders(user_id, created_at desc);

create or replace function public.activate_premium_from_qr_order(
  p_order_id text,
  p_user_id uuid,
  p_paid_at timestamptz
)
returns table(activated boolean, expires_at timestamptz)
language plpgsql
security invoker
set search_path = ''
as $function$
declare
  v_existing_user uuid;
  v_existing_expiry timestamptz;
  v_current_end timestamptz;
  v_next_end timestamptz;
begin
  insert into public.mp_qr_order_activations(order_id, user_id, expires_at)
  values (p_order_id, p_user_id, p_paid_at + interval '30 days')
  on conflict (order_id) do nothing;

  if not found then
    select a.user_id, a.expires_at into v_existing_user, v_existing_expiry
    from public.mp_qr_order_activations as a where a.order_id = p_order_id;
    if v_existing_user <> p_user_id then
      raise exception 'order is already linked to a different user';
    end if;
    return query select false, v_existing_expiry;
    return;
  end if;

  select s.current_period_end into v_current_end
  from public.user_subscriptions as s
  where s.user_id = p_user_id
  for update;

  v_next_end := greatest(coalesce(v_current_end, p_paid_at), p_paid_at) + interval '30 days';

  update public.mp_qr_order_activations
  set expires_at = v_next_end
  where order_id = p_order_id;

  insert into public.user_subscriptions(
    user_id, status, provider, current_period_end, updated_at
  ) values (
    p_user_id, 'active', 'mercadopago', v_next_end, now()
  )
  on conflict (user_id) do update set
    status = 'active',
    provider = 'mercadopago',
    current_period_end = greatest(
      coalesce(public.user_subscriptions.current_period_end, excluded.current_period_end),
      excluded.current_period_end
    ),
    updated_at = now();

  return query select true, v_next_end;
end;
$function$;

revoke all on function public.activate_premium_from_qr_order(text, uuid, timestamptz) from public, anon, authenticated;
grant execute on function public.activate_premium_from_qr_order(text, uuid, timestamptz) to service_role;
