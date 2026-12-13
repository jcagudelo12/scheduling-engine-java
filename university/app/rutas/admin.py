"""Administración del catálogo (protegida con la cabecera X-Admin-Clave)."""
from fastapi import APIRouter, Depends, HTTPException, Query

from .. import esquemas, reglas
from ..deps import conexion, solo_admin

router = APIRouter(tags=["administración"], dependencies=[Depends(solo_admin)])


def _horario_tuplas(horario: list[esquemas.Franja]):
    return [(f.dia, f.inicio, f.fin) for f in horario]


@router.post("/admin/grupos", status_code=201, summary="Crear un grupo", response_model=esquemas.GrupoRef)
def admin_crear(g: esquemas.GrupoNuevo, con=Depends(conexion)):
    reglas.crear_grupo(con, g.codigo, g.asignatura, g.cupo_total, g.cupo_libre, g.jornada, g.sede, _horario_tuplas(g.horario))
    return {"grupo": g.codigo}


@router.put("/admin/grupos/{codigo}", summary="Cambiar cupo, jornada, sede u horario de un grupo", response_model=esquemas.GrupoRef)
def admin_cambiar(codigo: str, g: esquemas.GrupoCambios, con=Depends(conexion)):
    """Solo se cambia lo que se envía (un campo en null borra jornada o sede). Al cambiar `cupo_total`, `cupo_libre`
    se mueve lo mismo, así los cupos ya ocupados se conservan."""
    cambios = {k: getattr(g, k) for k in g.model_fields_set}
    if "horario" in cambios:
        if g.horario is None:
            raise HTTPException(422, "horario no puede ser null.")
        cambios["horario"] = _horario_tuplas(g.horario)
    for k in ("cupo_total", "cupo_libre"):
        if k in cambios and cambios[k] is None:
            raise HTTPException(422, f"{k} no puede ser null.")
    reglas.actualizar_grupo(con, codigo, cambios)
    return {"grupo": codigo}


@router.delete("/admin/grupos/{codigo}", summary="Borrar un grupo", response_model=esquemas.GrupoBorrado)
def admin_borrar(codigo: str, forzar: bool = Query(False, description="Borra también las inscripciones del grupo"), con=Depends(conexion)):
    return {"grupo": codigo, "inscripciones_borradas": reglas.borrar_grupo(con, codigo, forzar)}


@router.put("/admin/asignaturas/{codigo}/creditos", summary="Cambiar los créditos de una asignatura",
            response_model=esquemas.CreditosCambiados)
def admin_creditos(codigo: str, c: esquemas.Creditos, con=Depends(conexion)):
    reglas.poner_creditos(con, codigo, c.creditos)
    return {"asignatura": codigo, "creditos": c.creditos}


@router.put("/admin/periodo/max-creditos", summary="Cambiar el tope de créditos del periodo activo", response_model=esquemas.TopeCambiado)
def admin_tope(t: esquemas.Tope, con=Depends(conexion)):
    return {"periodo": reglas.poner_tope_creditos(con, t.max_creditos), "max_creditos": t.max_creditos}
