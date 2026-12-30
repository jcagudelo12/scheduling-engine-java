-- Esquema mínimo de referencia para SQL Server 2017+ (el equivalente de university/db/001_esquema.sql de PostgreSQL).
-- Solo es una GUÍA para el área de TI: la universidad real tiene sus propias tablas. Lo que el SDK necesita son las
-- vistas sdk_* de 002 y 003. Ejecútelo dentro de la base (USE universidad;), con un usuario administrador.
-- Códigos de grupo y asignatura: solo letras, dígitos, punto, guion y guion bajo, de 1 a 64 caracteres.

CREATE TABLE periodos (
    codigo        VARCHAR(64) NOT NULL PRIMARY KEY,
    activo        BIT         NOT NULL DEFAULT 0,
    max_creditos  INT         NOT NULL DEFAULT 0 CHECK (max_creditos >= 0)   -- 0 = sin tope
);

CREATE TABLE asignaturas (
    codigo   VARCHAR(64)  NOT NULL PRIMARY KEY,
    nombre   NVARCHAR(200) NOT NULL,
    creditos INT          NOT NULL CHECK (creditos > 0)
);

CREATE TABLE grupos (
    codigo         VARCHAR(64) NOT NULL PRIMARY KEY,
    asignatura     VARCHAR(64) NOT NULL REFERENCES asignaturas (codigo) ON DELETE CASCADE,
    periodo        VARCHAR(64) NOT NULL REFERENCES periodos (codigo),
    cupo_total     INT         NOT NULL CHECK (cupo_total >= 0),
    cupo_libre     INT         NOT NULL,
    jornada        VARCHAR(64) NULL,
    sede           VARCHAR(64) NULL,
    -- 1 = grupo sin horario a propósito (virtual asincrónico, ADR 0022): no tiene filas en horarios.
    sin_horario    BIT         NOT NULL DEFAULT 0,
    -- Primer y último día de clases, ambos incluidos, de un grupo que dura solo parte del periodo (ADR 0025).
    -- NULL las dos = todo el periodo.
    fecha_inicio   DATE        NULL,
    fecha_fin      DATE        NULL,
    -- Última modificación, en UTC y con precisión de 100 ns (DATETIME2). SQL Server no la actualiza sola: la API de la
    -- universidad (o un disparador propio) debe poner SYSUTCDATETIME() en cada cambio del grupo. Si su tabla ya tiene
    -- otra columna de "última modificación", úsela en la vista (convertida a UTC si es hora local).
    actualizado_en DATETIME2(6) NOT NULL DEFAULT SYSUTCDATETIME(),
    CHECK ((fecha_inicio IS NULL AND fecha_fin IS NULL)
        OR (fecha_inicio IS NOT NULL AND fecha_fin IS NOT NULL AND fecha_inicio <= fecha_fin)),
    CHECK (cupo_libre >= 0 AND cupo_libre <= cupo_total)
);
CREATE INDEX grupos_asignatura ON grupos (asignatura);
CREATE INDEX grupos_periodo ON grupos (periodo);

CREATE TABLE horarios (
    id          BIGINT IDENTITY(1,1) PRIMARY KEY,
    grupo       VARCHAR(64) NOT NULL REFERENCES grupos (codigo) ON DELETE CASCADE,
    dia         INT         NOT NULL CHECK (dia BETWEEN 1 AND 7),   -- 1 = lunes ... 7 = domingo
    hora_inicio TIME(0)     NOT NULL,
    hora_fin    TIME(0)     NOT NULL,
    CHECK (hora_fin > hora_inicio)
);
CREATE INDEX horarios_grupo ON horarios (grupo);
