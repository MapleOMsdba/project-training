-- ClassLens MySQL 8.4 views, function and integrity triggers.
-- Run with the mysql command-line client (it understands DELIMITER).
SET NAMES utf8mb4;

CREATE OR REPLACE VIEW v_attendance AS
SELECT
    s.id AS session_id,
    st.id AS student_id,
    st.name AS label,
    s.class_id,
    CASE
        WHEN r.status IS NOT NULL THEN r.status
        WHEN sg.first_seen IS NOT NULL THEN 'auto'
        ELSE 'pending'
    END AS effective_status,
    sg.first_seen AS first_seen_at
FROM t_curriculum_schedule s
JOIN t_student st
  ON st.class_id = s.class_id AND st.active = 1
LEFT JOIN (
    SELECT curriculum_schedule_id AS session_id,
           student_id,
           MIN(ts) AS first_seen
    FROM t_sign
    WHERE direction = 1
    GROUP BY curriculum_schedule_id, student_id
) sg
  ON sg.session_id = s.id AND sg.student_id = st.id
LEFT JOIN attendance_review r
  ON r.session_id = s.id AND r.student_id = st.id;

CREATE OR REPLACE VIEW v_session_stats AS
SELECT
    s.id AS session_id,
    COUNT(a.student_id) AS expected,
    COALESCE(SUM(CASE WHEN a.effective_status IN ('auto', 'present') THEN 1 ELSE 0 END), 0) AS signed,
    COALESCE(SUM(CASE WHEN a.effective_status = 'pending' THEN 1 ELSE 0 END), 0) AS pending,
    COALESCE(SUM(CASE WHEN a.effective_status = 'absent' THEN 1 ELSE 0 END), 0) AS absent
FROM t_curriculum_schedule s
LEFT JOIN v_attendance a ON a.session_id = s.id
GROUP BY s.id;

DROP FUNCTION IF EXISTS fn_percent;
CREATE FUNCTION fn_percent(n BIGINT, d BIGINT)
RETURNS DECIMAL(7,1)
DETERMINISTIC
NO SQL
RETURN ROUND(100.0 * n / NULLIF(d, 0), 1);

CREATE OR REPLACE VIEW v_head_rate AS
SELECT
    session_id,
    SUM(heads_up) AS total_heads_up,
    SUM(assessable) AS total_assessable,
    fn_percent(SUM(heads_up), SUM(assessable)) AS heads_up_rate
FROM classroom_sample
GROUP BY session_id;

DROP TRIGGER IF EXISTS trg_review_bi;
DROP TRIGGER IF EXISTS trg_review_bu;

DELIMITER //
CREATE TRIGGER trg_review_bi
BEFORE INSERT ON attendance_review
FOR EACH ROW
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM t_curriculum_schedule s
        JOIN t_student st ON st.class_id = s.class_id
        WHERE s.id = NEW.session_id AND st.id = NEW.student_id
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'student is not in session class';
    END IF;
    SET NEW.updated_at = UTC_TIMESTAMP(3);
END//

CREATE TRIGGER trg_review_bu
BEFORE UPDATE ON attendance_review
FOR EACH ROW
BEGIN
    IF NEW.session_id <> OLD.session_id OR NEW.student_id <> OLD.student_id THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'review primary key is immutable';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM t_curriculum_schedule s
        JOIN t_student st ON st.class_id = s.class_id
        WHERE s.id = NEW.session_id AND st.id = NEW.student_id
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'student is not in session class';
    END IF;
    SET NEW.updated_at = UTC_TIMESTAMP(3);
END//
DELIMITER ;
