-- Tope de créditos propio de un estudiante (ADR 0024). Se puede aplicar sobre una base ya sembrada: la columna admite NULL,
-- así que no se pierden datos y nadie cambia de tope. Las vistas del SDK no cambian: el tope propio viaja en el token.

-- NULL = usa el tope del periodo. Con un número, ese tope REEMPLAZA al del periodo (mayor, menor o aunque no haya tope).
-- El rango es el mismo que acepta el motor en el claim max_credits del token.
ALTER TABLE estudiantes ADD COLUMN max_creditos integer CHECK (max_creditos BETWEEN 1 AND 500);
