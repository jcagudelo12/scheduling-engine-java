-- Esquema mínimo de referencia para MySQL 8+ y MariaDB 10.5+ (el equivalente de university/db/001_esquema.sql de PostgreSQL).
-- Solo es una GUÍA para el área de TI: la universidad real tiene sus propias tablas. Lo que el SDK necesita son las
-- vistas sdk_* de 002 y 003; estas tablas existen para poder probarlas.
-- Ejecútelo conectado a la base (USE universidad;), con un usuario administrador. Códigos de grupo y asignatura:
-- solo letras, dígitos, punto, guion y guion bajo, de 1 a 64 caracteres (reglas de identificadores del motor).

CREATE TABLE periodos (
    codigo        VARCHAR(64) PRIMARY KEY,
    activo        TINYINT(1)  NOT NULL DEFAULT 0,
    max_creditos  INT         NOT NULL DEFAULT 0 CHECK (max_creditos >= 0)   -- 0 = sin tope
);

CREATE TABLE asignaturas (
    codigo   VARCHAR(64)  PRIMARY KEY,
    nombre   VARCHAR(200) NOT NULL,
    creditos INT          NOT NULL CHECK (creditos > 0)
);

CREATE TABLE grupos (
    codigo         VARCHAR(64) PRIMARY KEY,
    asignatura     VARCHAR(64) NOT NULL,
    periodo        VARCHAR(64) NOT NULL,
    cupo_total     INT         NOT NULL CHECK (cupo_total >= 0),
    cupo_libre     INT         NOT NULL,
    jornada        VARCHAR(64) NULL,
    sede           VARCHAR(64) NULL,
    -- 1 = grupo sin horario a propósito (virtual asincrónico, ADR 0022): no tiene filas en horarios.
    sin_horario    TINYINT(1)  NOT NULL DEFAULT 0 CHECK (sin_horario IN (0, 1)),
    -- Primer y último día de clases, ambos incluidos, de un grupo que dura solo parte del periodo (ADR 0025).
    -- NULL las dos = todo el periodo.
    fecha_inicio   DATE        NULL,
    fecha_fin      DATE        NULL,
    -- Última modificación, en UTC y con microsegundos. TIMESTAMP(6) se actualiza sola en cada UPDATE (la API de la
    -- universidad no tiene que acordarse). Si su tabla ya tiene otra columna de "última modificación", úsela en la vista.
    actualizado_en TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CHECK (cupo_libre >= 0 AND cupo_libre <= cupo_total),
    CHECK ((fecha_inicio IS NULL AND fecha_fin IS NULL)
        OR (fecha_inicio IS NOT NULL AND fecha_fin IS NOT NULL AND fecha_inicio <= fecha_fin)),
    FOREIGN KEY (asignatura) REFERENCES asignaturas (codigo) ON DELETE CASCADE,
    FOREIGN KEY (periodo) REFERENCES periodos (codigo)
);
CREATE INDEX grupos_asignatura ON grupos (asignatura);
CREATE INDEX grupos_periodo ON grupos (periodo);

CREATE TABLE horarios (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    grupo       VARCHAR(64) NOT NULL,
    dia         INT         NOT NULL CHECK (dia BETWEEN 1 AND 7),   -- 1 = lunes ... 7 = domingo
    hora_inicio TIME        NOT NULL,
    hora_fin    TIME        NOT NULL,
    CHECK (hora_fin > hora_inicio),
    FOREIGN KEY (grupo) REFERENCES grupos (codigo) ON DELETE CASCADE
);
CREATE INDEX horarios_grupo ON horarios (grupo);
