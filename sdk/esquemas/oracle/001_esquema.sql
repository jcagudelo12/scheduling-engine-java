-- Esquema mínimo de referencia para Oracle 19c+ / 23ai (el equivalente de university/db/001_esquema.sql de PostgreSQL).
-- Solo es una GUÍA para el área de TI: la universidad real tiene sus propias tablas. Lo que el SDK necesita son las
-- vistas sdk_* de 002 y 003. Ejecútelo con el dueño del esquema (aquí: UNIVERSIDAD).
-- Códigos de grupo y asignatura: solo letras, dígitos, punto, guion y guion bajo, de 1 a 64 caracteres.

CREATE TABLE periodos (
    codigo        VARCHAR2(64) PRIMARY KEY,
    activo        NUMBER(1)    DEFAULT 0 NOT NULL,
    max_creditos  NUMBER(4)    DEFAULT 0 NOT NULL CHECK (max_creditos >= 0)   -- 0 = sin tope
);

CREATE TABLE asignaturas (
    codigo   VARCHAR2(64)  PRIMARY KEY,
    nombre   VARCHAR2(200) NOT NULL,
    creditos NUMBER(3)     NOT NULL CHECK (creditos > 0)
);

CREATE TABLE grupos (
    codigo         VARCHAR2(64) PRIMARY KEY,
    asignatura     VARCHAR2(64) NOT NULL REFERENCES asignaturas (codigo) ON DELETE CASCADE,
    periodo        VARCHAR2(64) NOT NULL REFERENCES periodos (codigo),
    cupo_total     NUMBER(6)    NOT NULL CHECK (cupo_total >= 0),
    cupo_libre     NUMBER(6)    NOT NULL,
    jornada        VARCHAR2(64),
    sede           VARCHAR2(64),
    -- 1 = grupo sin horario a propósito (virtual asincrónico, ADR 0022): no tiene filas en horarios.
    sin_horario    NUMBER(1)    DEFAULT 0 NOT NULL CHECK (sin_horario IN (0, 1)),
    -- Primer y último día de clases, ambos incluidos, de un grupo que dura solo parte del periodo (ADR 0025).
    -- NULL las dos = todo el periodo.
    fecha_inicio   DATE,
    fecha_fin      DATE,
    -- Última modificación, en UTC y con microsegundos. Oracle no la actualiza sola: la API de la universidad (o un
    -- disparador propio) debe ponerla en cada cambio del grupo. Si su tabla ya tiene otra columna de "última
    -- modificación", úsela en la vista (convertida a UTC si es hora local).
    actualizado_en TIMESTAMP(6) DEFAULT CAST(SYS_EXTRACT_UTC(SYSTIMESTAMP) AS TIMESTAMP) NOT NULL,
    CHECK ((fecha_inicio IS NULL AND fecha_fin IS NULL)
        OR (fecha_inicio IS NOT NULL AND fecha_fin IS NOT NULL AND fecha_inicio <= fecha_fin)),
    CHECK (cupo_libre >= 0 AND cupo_libre <= cupo_total)
);
CREATE INDEX grupos_asignatura ON grupos (asignatura);
CREATE INDEX grupos_periodo ON grupos (periodo);

CREATE TABLE horarios (
    id          NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    grupo       VARCHAR2(64) NOT NULL REFERENCES grupos (codigo) ON DELETE CASCADE,
    dia         NUMBER(1)    NOT NULL CHECK (dia BETWEEN 1 AND 7),   -- 1 = lunes ... 7 = domingo
    -- Oracle no tiene un tipo "hora sola": aquí va como texto 'HH:MM' (otras universidades usan minutos, o una fecha
    -- con hora). La vista lo convierte a minutos desde la medianoche.
    hora_inicio VARCHAR2(5)  NOT NULL,
    hora_fin    VARCHAR2(5)  NOT NULL,
    CHECK (hora_fin > hora_inicio)
);
CREATE INDEX horarios_grupo ON horarios (grupo);
