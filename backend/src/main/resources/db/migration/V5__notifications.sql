-- V5: in-app notifications (docs/DESIGN.md D-60): what happened for this user (a test published, a
-- copy graded or re-graded, copies sent, a reading done), with the page to open. Grouped ones (the
-- copies sent for one test) are one unread row whose item_count grows. A notification about a test
-- goes with the test; a user's go with the account.
create table notification (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    user_id varchar(255) not null,
    exam_id varchar(255),
    type varchar(32) not null,
    title varchar(255) not null,
    body text,
    link varchar(255),
    group_key varchar(255),
    item_count integer not null,
    created_at timestamp(6) with time zone not null,
    read_at timestamp(6) with time zone,
    primary key (id),
    constraint fk_notification_tenant foreign key (tenant_id) references tenant (id),
    constraint fk_notification_user foreign key (user_id) references users (id) on delete cascade,
    constraint fk_notification_exam foreign key (exam_id) references exam (id) on delete cascade
);
create index idx_notification_user_created on notification (user_id, created_at desc);
