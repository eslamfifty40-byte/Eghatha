-- إغاثة (Eghatha) — emergency demo tables. New tables only; touches nothing else.
create extension if not exists pgcrypto;

create table if not exists public.eghatha_vehicles (
  id uuid primary key default gen_random_uuid(),
  plate text not null unique,
  type text not null check (type in ('ambulance','police','fire')),
  activation_hash text not null,
  token_hash text,
  approved boolean not null default true,
  status text not null default 'offline' check (status in ('available','busy','offline')),
  lat double precision,
  lng double precision,
  last_seen timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.eghatha_citizens (
  id uuid primary key default gen_random_uuid(),
  phone text not null unique,
  token_hash text,
  created_at timestamptz not null default now()
);

create table if not exists public.eghatha_otps (
  phone text primary key,
  code_hash text not null,
  expires_at timestamptz not null
);

create table if not exists public.eghatha_requests (
  id uuid primary key default gen_random_uuid(),
  citizen_id uuid references public.eghatha_citizens(id),
  phone text not null,
  type text not null check (type in ('ambulance','police','fire')),
  lat double precision not null,
  lng double precision not null,
  note text default '',
  status text not null default 'searching'
    check (status in ('searching','assigned','accepted','enroute','arrived','done','cancelled','no_vehicle')),
  vehicle_id uuid references public.eghatha_vehicles(id),
  rejected jsonb not null default '[]'::jsonb,
  assigned_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.eghatha_admin (
  id int primary key default 1,
  password_hash text not null,
  token_hash text
);

alter table public.eghatha_vehicles enable row level security;
alter table public.eghatha_citizens enable row level security;
alter table public.eghatha_otps enable row level security;
alter table public.eghatha_requests enable row level security;
alter table public.eghatha_admin enable row level security;
-- No anon policies: all access goes through the eghatha-api Edge Function (service role).
