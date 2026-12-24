"""Consulta del catálogo."""
from fastapi import APIRouter, Depends

from .. import esquemas, reglas
from ..deps import CONEXION, estudiante_actual

router = APIRouter()


@router.get("/asignaturas/{codigo}/grupos", tags=["catálogo"], summary="Grupos de una asignatura (periodo activo)",
            response_model=esquemas.AsignaturaConGrupos)
def grupos_de(codigo: str, _: str = Depends(estudiante_actual), con=CONEXION):
    return reglas.grupos_de_asignatura(con, codigo)
