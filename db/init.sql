CREATE TABLE IF NOT EXISTS study_group (
    id INT PRIMARY KEY,
    name TEXT NOT NULL,
    faculty TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS lesson (
    id BIGSERIAL PRIMARY KEY,
    group_id INT NOT NULL REFERENCES study_group(id) ON DELETE CASCADE,
    day DATE NOT NULL,
    time_start TIME NOT NULL,
    time_end TIME NOT NULL,
    subject TEXT NOT NULL,
    lesson_type TEXT NOT NULL DEFAULT '',
    teacher TEXT NOT NULL DEFAULT '',
    building_id INT,
    room TEXT NOT NULL DEFAULT ''
);

CREATE INDEX IF NOT EXISTS idx_lesson_group_day ON lesson (group_id, day);

CREATE TABLE IF NOT EXISTS week_sync (
    group_id INT NOT NULL REFERENCES study_group(id) ON DELETE CASCADE,
    week_start DATE NOT NULL,
    fetched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    status TEXT NOT NULL DEFAULT 'ok',
    PRIMARY KEY (group_id, week_start)
);

INSERT INTO study_group (id, name, faculty)
VALUES (10001, '5130904/40104', 'ИКНК')
ON CONFLICT (id) DO NOTHING;
