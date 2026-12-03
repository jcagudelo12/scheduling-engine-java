-- Esquema de la universidad simulada. Nombres en español; los códigos de grupo y asignatura cumplen
-- las reglas de identificadores del motor ([A-Za-z0-9._-], 1 a 64 caracteres) para que el SDK
-- pueda usarlos tal cual como section_id y course_id.

CREATE TABLE periodos (
    codigo        text PRIMARY KEY CHECK (codigo ~ '^[A-Za-z0-9._-]{1,64}$'),
    activo        boolean NOT NULL DEFAULT false,
    max_creditos  integer NOT NULL DEFAULT 0 CHECK (max_creditos >= 0)   -- 0 = sin tope
);
-- A lo sumo un periodo activo.
CREATE UNIQUE INDEX periodos_un_activo ON periodos (activo) WHERE activo;

CREATE TABLE programas (
    slug       text PRIMARY KEY,
    nombre     text NOT NULL,
    pensum     text,
    fuente_url text
);

CREATE TABLE asignaturas (
    codigo   text PRIMARY KEY CHECK (codigo ~ '^[A-Za-z0-9._-]{1,64}$'),
    nombre   text NOT NULL,
    creditos integer NOT NULL CHECK (creditos > 0)
);

CREATE TABLE plan_estudios (
    programa   text NOT NULL REFERENCES programas (slug) ON DELETE CASCADE,
    nivel      integer NOT NULL CHECK (nivel >= 1),
    asignatura text NOT NULL REFERENCES asignaturas (codigo) ON DELETE CASCADE,
    PRIMARY KEY (programa, nivel, asignatura)
);

CREATE TABLE grupos (
    codigo        text PRIMARY KEY CHECK (codigo ~ '^[A-Za-z0-9._-]{1,64}$'),
    asignatura    text NOT NULL REFERENCES asignaturas (codigo) ON DELETE CASCADE,
    periodo       text NOT NULL REFERENCES periodos (codigo),
    cupo_total    integer NOT NULL CHECK (cupo_total >= 0),
    cupo_libre    integer NOT NULL,
    jornada       text CHECK (jornada IS NULL OR (char_length(jornada) <= 64 AND jornada !~ '[[:cntrl:]]')),
    sede          text CHECK (sede IS NULL OR (char_length(sede) <= 64 AND sede !~ '[[:cntrl:]]')),
    actualizado_en timestamptz NOT NULL DEFAULT now(),
    CHECK (cupo_libre >= 0 AND cupo_libre <= cupo_total)
);
CREATE INDEX grupos_asignatura ON grupos (asignatura);
CREATE INDEX grupos_periodo ON grupos (periodo);

CREATE TABLE horarios (
    id          bigserial PRIMARY KEY,
    grupo       text NOT NULL REFERENCES grupos (codigo) ON DELETE CASCADE,
    dia         integer NOT NULL CHECK (dia BETWEEN 1 AND 7),   -- 1 = lunes ... 7 = domingo
    hora_inicio time NOT NULL,
    hora_fin    time NOT NULL,
    CHECK (hora_fin > hora_inicio)
);
CREATE INDEX horarios_grupo ON horarios (grupo);

CREATE TABLE estudiantes (
    codigo     text PRIMARY KEY CHECK (codigo ~ '^[A-Za-z0-9._-]{1,64}$'),
    nombre     text NOT NULL,
    programa   text NOT NULL REFERENCES programas (slug),
    semestre   integer NOT NULL CHECK (semestre >= 1),
    clave_hash text NOT NULL
);

CREATE TABLE inscripciones (
    estudiante text NOT NULL REFERENCES estudiantes (codigo) ON DELETE CASCADE,
    grupo      text NOT NULL REFERENCES grupos (codigo) ON DELETE CASCADE,
    creada_en  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (estudiante, grupo)
);
CREATE INDEX inscripciones_grupo ON inscripciones (grupo);
