create table processed_messages (
    consumer     varchar(100) not null,
    message_id   varchar(100) not null,
    processed_at timestamptz  not null default now(),
    primary key (consumer, message_id)
);

create table sales_by_minute (
    event_id      bigint      not null,
    minute        timestamptz not null,
    orders_count  integer     not null default 0,
    seats_count   integer     not null default 0,
    revenue_cents bigint      not null default 0,
    primary key (event_id, minute)
);
