package sched.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Los nombres de solver aceptados por la configuración. */
class SolverKindTest {

    @Test
    void parsesTheTwoKnownNames() {
        assertEquals(SolverKind.FORWARD_CHECKING, SolverKind.parse("forward-checking"));
        assertEquals(SolverKind.BACKTRACKING, SolverKind.parse("backtracking"));
        assertInstanceOf(ForwardCheckingSolver.class, SolverKind.FORWARD_CHECKING.create());
        assertInstanceOf(BacktrackingSolver.class, SolverKind.BACKTRACKING.create());
    }

    @Test
    void rejectsUnknownNames() {
        assertThrows(IllegalArgumentException.class, () -> SolverKind.parse("greedy"));
        assertThrows(IllegalArgumentException.class, () -> SolverKind.parse("Forward-Checking"));
        assertThrows(IllegalArgumentException.class, () -> SolverKind.parse(null));
    }
}
