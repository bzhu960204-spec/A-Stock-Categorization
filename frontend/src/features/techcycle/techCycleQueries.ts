import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createTechCycle,
  createTechCyclePhase,
  deleteTechCycle,
  deleteTechCyclePhase,
  getTechCyclePhases,
  getTechCycles,
  updateTechCycle,
  updateTechCyclePhase,
  type TechCycle,
  type TechCyclePhase,
  type TechCycleRequest,
} from '../../api';
import type { PhasePayload } from './techCycleUtils';

const TECH_CYCLES_KEY = ['tech-cycles'] as const;
const phasesKey = (cycleId: number | null) => [...TECH_CYCLES_KEY, 'phases', cycleId] as const;

export type CycleInput = TechCycleRequest;

export function useTechCycles() {
  const query = useQuery({
    queryKey: TECH_CYCLES_KEY,
    queryFn: async ({ signal }) => (await getTechCycles(signal)).data,
  });
  return query.data ?? EMPTY_CYCLES;
}

export function usePhases(cycleId: number | null) {
  const query = useQuery({
    queryKey: phasesKey(cycleId),
    queryFn: async ({ signal }) => (await getTechCyclePhases(cycleId!, signal)).data,
    enabled: cycleId != null,
  });
  return { phases: query.data ?? EMPTY_PHASES, loading: cycleId != null && query.isPending };
}

const EMPTY_CYCLES: TechCycle[] = [];
const EMPTY_PHASES: TechCyclePhase[] = [];

export function useTechCycleApi() {
  const queryClient = useQueryClient();
  // The cycles key is a prefix of every phases key, so this refreshes both.
  const refresh = () => queryClient.invalidateQueries({ queryKey: TECH_CYCLES_KEY });
  const refreshPhases = (cycleId: number) => queryClient.invalidateQueries({ queryKey: phasesKey(cycleId) });

  return {
    createCycle: async (c: CycleInput) => {
      await createTechCycle(c);
      await refresh();
    },
    updateCycle: async (id: number, c: CycleInput) => {
      await updateTechCycle(id, c);
      await refresh();
    },
    deleteCycle: async (id: number) => {
      await deleteTechCycle(id);
      await refresh();
    },
    createPhase: async (cycleId: number, p: PhasePayload) => {
      await createTechCyclePhase(cycleId, p);
      await refreshPhases(cycleId);
    },
    updatePhase: async (cycleId: number, phaseId: number, p: PhasePayload) => {
      await updateTechCyclePhase(cycleId, phaseId, p);
      await refreshPhases(cycleId);
    },
    deletePhase: async (cycleId: number, phaseId: number) => {
      await deleteTechCyclePhase(cycleId, phaseId);
      await refreshPhases(cycleId);
    },
  };
}
