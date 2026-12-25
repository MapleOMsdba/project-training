-- ClassLens standalone MySQL 8.4 schema.
-- Used after the target database has been created and selected by the caller.
SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TABLE t_teacher (
    id BIGINT PRIMARY KEY,
    name VARCHAR(80) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE app_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'TEACHER',
    teacher_id BIGINT NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_app_user_username (username),
    CONSTRAINT fk_app_user_teacher FOREIGN KEY (teacher_id) REFERENCES t_teacher(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_course (
    id BIGINT PRIMARY KEY,
    label VARCHAR(120) NOT NULL,
    UNIQUE KEY uk_course_label (label)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_class (
    id BIGINT PRIMARY KEY,
    label VARCHAR(120) NOT NULL,
    lib_id BIGINT NULL,
    UNIQUE KEY uk_class_label (label)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_student (
    id BIGINT PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    class_id BIGINT NOT NULL,
    img_id VARCHAR(120) NOT NULL,
    active TINYINT(1) NOT NULL DEFAULT 1,
    UNIQUE KEY uk_student_img_id (img_id),
    KEY idx_student_class (class_id),
    CONSTRAINT fk_student_class FOREIGN KEY (class_id) REFERENCES t_class(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_camera (
    id BIGINT PRIMARY KEY,
    cameraname VARCHAR(120) NOT NULL,
    channel INT NOT NULL,
    rtsp_addr VARCHAR(255) NULL,
    direction INT NOT NULL DEFAULT 1,
    UNIQUE KEY uk_camera_name (cameraname)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_classroom (
    id BIGINT PRIMARY KEY,
    label VARCHAR(120) NOT NULL,
    camera_id BIGINT NULL,
    time_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai',
    UNIQUE KEY uk_classroom_label (label),
    UNIQUE KEY uk_classroom_camera (camera_id),
    CONSTRAINT fk_classroom_camera FOREIGN KEY (camera_id) REFERENCES t_camera(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_curriculum_schedule (
    id BIGINT PRIMARY KEY,
    day DATE NOT NULL,
    start_time TIME NOT NULL,
    stop_time TIME NOT NULL,
    course_id BIGINT NOT NULL,
    teacher_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    classroom_id BIGINT NOT NULL,
    CONSTRAINT ck_schedule_time CHECK (start_time < stop_time),
    KEY idx_schedule_classroom_day (classroom_id, day, start_time),
    KEY idx_schedule_teacher_day (teacher_id, day, start_time),
    CONSTRAINT fk_schedule_course FOREIGN KEY (course_id) REFERENCES t_course(id),
    CONSTRAINT fk_schedule_teacher FOREIGN KEY (teacher_id) REFERENCES t_teacher(id),
    CONSTRAINT fk_schedule_class FOREIGN KEY (class_id) REFERENCES t_class(id),
    CONSTRAINT fk_schedule_classroom FOREIGN KEY (classroom_id) REFERENCES t_classroom(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_signtype (
    id BIGINT PRIMARY KEY,
    direction INT NOT NULL,
    label VARCHAR(32) NOT NULL,
    UNIQUE KEY uk_signtype_direction (direction)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_sign (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    ts DATETIME(3) NOT NULL,
    student_id BIGINT NOT NULL,
    curriculum_schedule_id BIGINT NOT NULL,
    direction INT NOT NULL,
    picture VARCHAR(255) NULL,
    KEY idx_sign_session_student_dir_ts (curriculum_schedule_id, student_id, direction, ts),
    CONSTRAINT fk_sign_student FOREIGN KEY (student_id) REFERENCES t_student(id),
    CONSTRAINT fk_sign_schedule FOREIGN KEY (curriculum_schedule_id) REFERENCES t_curriculum_schedule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE attendance_review (
    session_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    status VARCHAR(12) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (session_id, student_id),
    CONSTRAINT ck_review_status CHECK (status IN ('present', 'absent')),
    CONSTRAINT fk_review_session FOREIGN KEY (session_id) REFERENCES t_curriculum_schedule(id),
    CONSTRAINT fk_review_student FOREIGN KEY (student_id) REFERENCES t_student(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE classroom_sample (
    session_id BIGINT NOT NULL,
    sampled_at DATETIME(3) NOT NULL,
    visible INT NOT NULL,
    assessable INT NOT NULL,
    heads_up INT NOT NULL,
    PRIMARY KEY (session_id, sampled_at),
    CONSTRAINT ck_sample_counts CHECK (visible >= 0 AND assessable >= 0 AND heads_up >= 0
        AND heads_up <= assessable AND assessable <= visible),
    CONSTRAINT fk_sample_session FOREIGN KEY (session_id) REFERENCES t_curriculum_schedule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE lesson_segment (
    session_id BIGINT NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    activity VARCHAR(64) NOT NULL,
    PRIMARY KEY (session_id, start_time),
    CONSTRAINT ck_segment_time CHECK (start_time < end_time),
    CONSTRAINT fk_segment_session FOREIGN KEY (session_id) REFERENCES t_curriculum_schedule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE lesson_summary (
    session_id BIGINT PRIMARY KEY,
    summary TEXT NOT NULL,
    model VARCHAR(96) NOT NULL,
    generated_at DATETIME(3) NOT NULL,
    CONSTRAINT fk_summary_session FOREIGN KEY (session_id) REFERENCES t_curriculum_schedule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE event_receipt (
    camera_id BIGINT NOT NULL,
    event_key VARCHAR(191) NOT NULL,
    received_at DATETIME(3) NOT NULL,
    stage VARCHAR(16) NOT NULL,
    sign_id BIGINT NULL,
    msg_id INT NULL,
    trigger_at DATETIME(3) NULL,
    reason_code VARCHAR(32) NULL,
    source VARCHAR(8) NULL,
    payload_digest CHAR(64) NULL,
    PRIMARY KEY (camera_id, event_key),
    CONSTRAINT fk_receipt_camera FOREIGN KEY (camera_id) REFERENCES t_camera(id),
    CONSTRAINT fk_receipt_sign FOREIGN KEY (sign_id) REFERENCES t_sign(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE edge_sync_cursor (
    camera_id BIGINT NOT NULL,
    msg_id INT NOT NULL,
    window_end DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (camera_id, msg_id),
    CONSTRAINT fk_cursor_camera FOREIGN KEY (camera_id) REFERENCES t_camera(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE camera_edge_binding (
    camera_id BIGINT PRIMARY KEY,
    device_id VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_edge_binding_device (device_id),
    CONSTRAINT fk_binding_camera FOREIGN KEY (camera_id) REFERENCES t_camera(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ingest_anomaly (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    received_at DATETIME(3) NOT NULL,
    source VARCHAR(8) NOT NULL,
    camera_name_raw VARCHAR(120) NULL,
    channel INT NULL,
    device_id VARCHAR(128) NULL,
    msg_id INT NULL,
    event_key VARCHAR(191) NULL,
    reason_code VARCHAR(40) NOT NULL,
    payload_digest CHAR(64) NULL,
    raw_meta VARCHAR(2000) NULL,
    expires_at DATETIME(3) NOT NULL,
    KEY idx_anomaly_received (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
