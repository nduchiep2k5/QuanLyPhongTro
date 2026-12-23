create sequence room_code_seq;

create index ix_rooms_code_upper on rooms (upper(code));
