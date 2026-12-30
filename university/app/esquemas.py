"""Formas de las peticiones y respuestas de la API. Las reglas de forma (largos, patrones, rangos) viven AQUÍ, una sola vez:
Pydantic las aplica (422 si no se cumplen) y OpenAPI las muestra en /docs."""
from datetime import date, datetime, time
from typing import Annotated

from pydantic import BaseModel, Field, PlainSerializer

from .reglas import MAX_LOTE
from .tokens import MAX_CREDITOS

ID = r"^[A-Za-z0-9._-]{1,64}$"
TEXTO = r"^[^\x00-\x1f\x7f]{1,64}$"   # jornada y sede: libre, hasta 64 caracteres, sin caracteres de control

CodigoGrupo = Annotated[str, Field(pattern=ID, description="Código de grupo: letras, números, `.`, `_` y `-` (1 a 64 caracteres)")]
CodigoAsignatura = Annotated[str, Field(pattern=ID, description="Código de asignatura: letras, números, `.`, `_` y `-` (1 a 64 caracteres)")]
Texto = Annotated[str, Field(pattern=TEXTO)]
Dia = Annotated[int, Field(ge=1, le=7, description="1 = lunes ... 7 = domingo")]
# La API siempre ha escrito la fecha con isoformat() ("+00:00"); el serializador de Pydantic usaría "Z".
Fecha = Annotated[datetime, PlainSerializer(lambda d: d.isoformat(), return_type=str)]
# Fechas de un grupo que dura solo parte del periodo (ADR 0025): en las respuestas, la clave ni siquiera aparece si no hay fecha.
FechaDeGrupo = Annotated[date | None, Field(exclude_if=lambda d: d is None)]


# ------------------------------------------------------------------ peticiones
class Credenciales(BaseModel):
    codigo: str = Field(max_length=64, examples=["E000001"])
    clave: str = Field(max_length=128, description="Hasta 128 caracteres. bcrypt solo usa los primeros 72 BYTES (UTF-8): "
                                                   "lo que pase de ahí no cuenta para la verificación.")


class Inscribir(BaseModel):
    grupo: CodigoGrupo = Field(examples=["algebra-lineal-3cr-1a2b3c4d-00"])


class InscribirLote(BaseModel):
    grupos: list[CodigoGrupo] = Field(min_length=1, max_length=MAX_LOTE,
                                      description="Códigos de grupo (uno por asignatura), por ejemplo los de una combinación del motor")


class Franja(BaseModel):
    dia: Dia
    inicio: time = Field(examples=["08:00"])
    fin: time = Field(examples=["10:00"])


class GrupoNuevo(BaseModel):
    codigo: CodigoGrupo
    asignatura: CodigoAsignatura
    cupo_total: int = Field(ge=0)
    cupo_libre: int | None = Field(default=None, ge=0, description="Si no se indica, es igual a cupo_total")
    jornada: Texto | None = None
    sede: Texto | None = None
    horario: list[Franja] = Field(default_factory=list, description="Al menos una franja, salvo con `sin_horario`")
    sin_horario: bool = Field(default=False, description="Grupo virtual sin horario: exige `horario` vacío o ausente")
    fecha_inicio: date | None = Field(default=None, examples=["2027-01-18"], description="Primer día de clases, incluido, si el "
                                      "grupo dura solo parte del periodo. Va junto con `fecha_fin`")
    fecha_fin: date | None = Field(default=None, examples=["2027-03-14"], description="Último día de clases, incluido")


class GrupoCambios(BaseModel):
    cupo_total: int | None = Field(default=None, ge=0)
    cupo_libre: int | None = Field(default=None, ge=0)
    jornada: Texto | None = None
    sede: Texto | None = None
    horario: list[Franja] | None = Field(default=None, description="Con franjas, quita la marca `sin_horario`")
    sin_horario: bool | None = Field(default=None, description="`true` borra las franjas; `false` exige mandar `horario`")
    fecha_inicio: date | None = Field(default=None, description="`null` en las dos fechas las quita (vuelve a durar todo el periodo)")
    fecha_fin: date | None = None


class Creditos(BaseModel):
    creditos: int = Field(ge=1, le=20)


class Tope(BaseModel):
    max_creditos: int = Field(ge=0, description="0 = sin tope")


class TopeEstudiante(BaseModel):
    max_creditos: int | None = Field(strict=True, ge=1, le=MAX_CREDITOS,
                                     description="Tope propio del estudiante; `null` lo quita (vuelve a regir el del periodo)")


# ------------------------------------------------------------------ respuestas (el JSON es el de siempre)
class Salud(BaseModel):
    estado: str


class EstudianteBasico(BaseModel):
    codigo: str
    nombre: str
    programa: str
    semestre: int


class Sesion(BaseModel):
    token: str
    expira_en: int
    estudiante: EstudianteBasico


class Yo(BaseModel):
    codigo: str
    nombre: str
    programa: str
    programa_nombre: str
    semestre: int


class Asignatura(BaseModel):
    codigo: str
    nombre: str
    creditos: int


class Periodo(BaseModel):
    codigo: str
    max_creditos: int


class FranjaSalida(BaseModel):
    dia: int
    inicio: str
    fin: str


class InscripcionSalida(BaseModel):
    grupo: str
    asignatura: str
    asignatura_nombre: str
    creditos: int
    jornada: str | None
    sede: str | None
    creada_en: Fecha
    horario: list[FranjaSalida]
    sin_horario: bool
    fecha_inicio: FechaDeGrupo = None
    fecha_fin: FechaDeGrupo = None


class MisInscripciones(BaseModel):
    periodo: Periodo | None
    creditos: int
    tope_creditos: int = Field(description="Tope que rige para este estudiante (el propio o el del periodo); 0 = sin tope")
    inscripciones: list[InscripcionSalida]


class GrupoSalida(BaseModel):
    codigo: str
    cupo_total: int
    cupo_libre: int
    jornada: str | None
    sede: str | None
    horario: list[FranjaSalida]
    sin_horario: bool
    fecha_inicio: FechaDeGrupo = None
    fecha_fin: FechaDeGrupo = None


class AsignaturaConGrupos(Asignatura):
    grupos: list[GrupoSalida]


class Inscrita(BaseModel):
    grupo: str
    asignatura: str
    cupo_libre: int


class LoteInscrito(BaseModel):
    inscritas: list[Inscrita]
    creditos: int


class Cancelada(BaseModel):
    grupo: str
    cupo_libre: int


class GrupoRef(BaseModel):
    grupo: str


class GrupoBorrado(BaseModel):
    grupo: str
    inscripciones_borradas: int


class CreditosCambiados(BaseModel):
    asignatura: str
    creditos: int


class TopeCambiado(BaseModel):
    periodo: str
    max_creditos: int


class TopeDeEstudianteCambiado(BaseModel):
    estudiante: str
    max_creditos: int | None
