create table if not exists asset_nodes (
    id varchar(128) primary key,
    parent_id varchar(128),
    project_id varchar(128) not null,
    name varchar(255) not null,
    type varchar(32) not null,
    system_code varchar(64) not null,
    low_risk_writable boolean not null
);

create table if not exists point_definitions (
    point_code varchar(128) primary key,
    device_id varchar(128) not null,
    project_id varchar(128) not null,
    display_name varchar(255) not null,
    unit varchar(32) not null,
    scale double precision not null,
    high_threshold double precision,
    low_threshold double precision,
    low_risk_writable boolean not null,
    energy_aggregation_mode varchar(32) not null default 'NONE',
    include_in_energy boolean not null default false,
    baseline_daily_kwh double precision
);

create table if not exists alarm_events (
    id varchar(128) primary key,
    project_id varchar(128) not null,
    device_id varchar(128) not null,
    point_code varchar(128) not null,
    title varchar(255) not null,
    severity varchar(32) not null,
    status varchar(32) not null,
    message varchar(512) not null,
    opened_at bigint not null
);

create table if not exists recommendations (
    id varchar(128) primary key,
    alarm_id varchar(128) not null,
    project_id varchar(128) not null,
    scene_code varchar(64) not null,
    title varchar(255) not null,
    summary varchar(512) not null,
    expected_benefit varchar(255) not null,
    manual_confirmation_required boolean not null
);

create table if not exists work_orders (
    id varchar(128) primary key,
    project_id varchar(128) not null,
    title varchar(255) not null,
    assignee varchar(128) not null,
    status varchar(32) not null,
    source_alarm_id varchar(128),
    created_at bigint not null
);

create table if not exists patrol_tasks (
    id varchar(128) primary key,
    project_id varchar(128) not null,
    title varchar(255) not null,
    route_name varchar(255) not null,
    assignee varchar(128) not null,
    status varchar(32) not null,
    planned_at bigint not null
);

create table if not exists telemetry_records (
    project_id varchar(128) not null,
    device_id varchar(128) not null,
    point_code varchar(128) not null,
    ts bigint not null,
    reading_value double precision not null,
    quality varchar(32) not null,
    unit varchar(32) not null,
    primary key (project_id, device_id, point_code, ts)
);

alter table point_definitions add column if not exists energy_aggregation_mode varchar(32) not null default 'NONE';
alter table point_definitions add column if not exists include_in_energy boolean not null default false;
alter table point_definitions add column if not exists baseline_daily_kwh double precision;

create index if not exists idx_telemetry_project_ts on telemetry_records (project_id, ts);
create index if not exists idx_telemetry_project_point_ts on telemetry_records (project_id, point_code, ts);

create table if not exists control_audit (
    command_id varchar(128) primary key,
    project_id varchar(128) not null,
    device_id varchar(128) not null,
    point_code varchar(128) not null,
    action varchar(64) not null,
    requested_by varchar(128) not null,
    approved boolean not null,
    executed boolean not null,
    message varchar(512),
    submitted_at bigint not null,
    executed_at bigint
);

create table if not exists app_users (
    username varchar(128) primary key,
    password_hash varchar(255) not null,
    display_name varchar(255) not null,
    roles_csv varchar(512) not null,
    projects_csv varchar(512) not null,
    active boolean not null
);

create table if not exists app_sessions (
    token varchar(128) primary key,
    username varchar(128) not null,
    expires_at bigint not null
);

create table if not exists gateway_collectors (
    collector_id varchar(128) primary key,
    protocol varchar(32) not null,
    project_id varchar(128) not null,
    device_id varchar(128) not null,
    endpoint varchar(512) not null,
    unit_id integer,
    username varchar(128),
    password varchar(255),
    enabled boolean not null,
    poll_interval_millis bigint not null,
    notes varchar(512),
    updated_at bigint not null
);

create table if not exists gateway_collector_points (
    collector_id varchar(128) not null,
    point_code varchar(128) not null,
    address varchar(255) not null,
    unit varchar(32) not null,
    scale double precision not null,
    data_type varchar(32) not null default 'FLOAT',
    attribute varchar(32) not null default 'READ',
    sort_order integer not null,
    primary key (collector_id, point_code)
);

alter table gateway_collector_points add column if not exists data_type varchar(32) not null default 'FLOAT';
alter table gateway_collector_points add column if not exists attribute varchar(32) not null default 'READ';

create table if not exists gateway_runtime_status (
    gateway_id varchar(128) primary key,
    mode varchar(32) not null,
    configured_collectors integer not null,
    active_collectors integer not null,
    last_published_at bigint not null,
    config_sync_source varchar(64) not null,
    config_sync_state varchar(32) not null,
    config_sync_last_synced_at bigint not null,
    config_sync_last_error varchar(512),
    updated_at bigint not null
);

create table if not exists gateway_runtime_collectors (
    gateway_id varchar(128) not null,
    collector_id varchar(128) not null,
    protocol varchar(32) not null,
    enabled boolean not null,
    state varchar(32) not null,
    last_collected_at bigint not null,
    last_published_at bigint not null,
    point_count integer not null,
    last_error varchar(512),
    primary key (gateway_id, collector_id)
);
