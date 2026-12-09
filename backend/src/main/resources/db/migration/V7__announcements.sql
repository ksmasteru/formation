-- V7: announcements to the whole formation (docs/DESIGN.md D-63): a title and a message from the
-- trainer or an assistant, kept for the Annonces page and told through the bell. A notification of
-- an announcement goes with it.
create table announcement (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    title varchar(150) not null,
    body text not null,
    author_id varchar(255) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint fk_announcement_tenant foreign key (tenant_id) references tenant (id)
);
create index idx_announcement_tenant_created on announcement (tenant_id, created_at desc);

alter table notification add column announcement_id varchar(255);
alter table notification add constraint fk_notification_announcement
    foreign key (announcement_id) references announcement (id) on delete cascade;
