"""Administración del catálogo (protegida con la cabecera X-Admin-Clave)."""
from fastapi import APIRouter, Depends, HTTPException, Query

from .. import esquemas, reglas
from ..deps import CONEXION, solo_admin

router = APIRouter(tags=["administración"], dependencies=[Depends(solo_admin)])


def _horario_tuplas(horario: list[esquemas.Franja]):
    return [(f.dia, f.inicio, f.fin) for f in horario]


@router.post("/admin/grupos", status_code=201, summary="Crear un grupo", response_model=esquemas.GrupoRef)
def admin_crear(g: esquemas.GrupoNuevo, con=CONEXION):
    reglas.crear_grupo(con, g.codigo, g.asignatura, g.cupo_total, g.cupo_libre, g.jornada, g.sede, _horario_tuplas(g.horario),
                       g.sin_horario, g.fecha_inicio, g.fecha_fin)
    return {"grupo": g.codigo}


@router.put("/admin/grupos/{codigo}", summary="Cambiar cupo, jornada, sede, horario o fechas de un grupo", response_model=esquemas.GrupoRef)
def admin_cambiar(codigo: str, g: esquemas.GrupoCambios, con=CONEXION):
    """Solo se cambia lo que se envía (un campo en null borra jornada o sede). Al cambiar `cupo_total`, `cupo_libre`
    se mueve lo mismo, así los cupos ya ocupados se conservan. `sin_horario: true` deja el grupo sin franjas (virtual);
    mandar un `horario` con franjas quita esa marca. `fecha_inicio` y `fecha_fin` van las dos o ninguna: en null las dos,
    el grupo vuelve a durar todo el periodo. No se revisan las inscripciones que ya existen."""
    cambios = {k: getattr(g, k) for k in g.model_fields_set}
    if "horario" in cambios:
        if g.horario is None:
            raise HTTPException(422, "horario no puede ser null.")
        cambios["horario"] = _horario_tuplas(g.horario)
    for k in ("cupo_total", "cupo_libre", "sin_horario"):
        if k in cambios and cambios[k] is None:
            raise HTTPException(422, f"{k} no puede ser null.")
    reglas.actualizar_grupo(con, codigo, cambios)
    return {"grupo": codigo}


@router.delete("/admin/grupos/{codigo}", summary="Borrar un grupo", response_model=esquemas.GrupoBorrado)
def admin_borrar(codigo: str, forzar: bool = Query(False, description="Borra también las inscripciones del grupo"), con=CONEXION):
    return {"grupo": codigo, "inscripciones_borradas": reglas.borrar_grupo(con, codigo, forzar)}


@router.put("/admin/asignaturas/{codigo}/creditos", summary="Cambiar los créditos de una asignatura",
            response_model=esquemas.CreditosCambiados)
def admin_creditos(codigo: str, c: esquemas.Creditos, con=CONEXION):
    reglas.poner_creditos(con, codigo, c.creditos)
    return {"asignatura": codigo, "creditos": c.creditos}


@router.put("/admin/periodo/max-creditos", summary="Cambiar el tope de créditos del periodo activo", response_model=esquemas.TopeCambiado)
def admin_tope(t: esquemas.Tope, con=CONEXION):
    return {"periodo": reglas.poner_tope_creditos(con, t.max_creditos), "max_creditos": t.max_creditos}


@router.put("/admin/estudiantes/{codigo}/max-creditos", summary="Fijar o quitar el tope de créditos propio de un estudiante",
            response_model=esquemas.TopeDeEstudianteCambiado)
def admin_tope_estudiante(codigo: str, t: esquemas.TopeEstudiante, con=CONEXION):
    """El tope propio REEMPLAZA al del periodo; `null` lo quita. No borra inscripciones. El motor lo ve en el siguiente token."""
    reglas.poner_tope_de_estudiante(con, codigo, t.max_creditos)
    return {"estudiante": codigo, "max_creditos": t.max_creditos}
