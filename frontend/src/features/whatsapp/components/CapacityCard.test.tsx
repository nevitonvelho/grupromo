import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { capacityApi, groupsFor, type Capacity, type NumberUsage } from '../api/capacityApi';
import { CapacityCard } from './CapacityCard';

const number: NumberUsage = { id: 'a', name: 'Vendas A', status: 'CONNECTED', sentToday: 170, sentThisHour: 12, groups: 45,
  groupsNotAdmin: 0, inCampaign: true, ready: true };
const capacity: Capacity = {
  level: 'SHORT', maxPerHour: 30, maxPerDay: 200, peakPerDay: 180, offersPerGroup: 4, ready: 1, needed: 2, recommended: 3,
  activeGroups: 45, groupsFit: 40, groupsWithoutNumber: 0, groupsWithoutReserve: 45,
  numbers: [number, { ...number, id: 'b', name: 'Vendas B', sentToday: 0, groups: 0, inCampaign: false, ready: false }],
  groupsAtRisk: [{ id: 'g', name: 'Ofertas #45', onlyNumber: 'Vendas A' }],
};

it('diz quantos números faltam, aproveita os parados e lista grupos sem reserva', async () => {
  vi.spyOn(capacityApi, 'get').mockResolvedValue(capacity);
  render(<QueryClientProvider client={new QueryClient()}><CapacityCard /></QueryClientProvider>);

  expect(await screen.findByText('Faltam números para o seu movimento')).toBeInTheDocument();
  expect(screen.getByText(/Aproveite 1 número parado abaixo e compre mais 1\./)).toBeInTheDocument();
  await userEvent.click(screen.getByText('Ver grupos'));
  expect(await screen.findByText('Ofertas #45')).toBeInTheDocument();
  vi.restoreAllMocks();
});

it('mostra até quantos grupos cada quantidade de números atende', async () => {
  vi.spyOn(capacityApi, 'get').mockResolvedValue({ ...capacity, level: 'OK', ready: 2, needed: 1, recommended: 2,
    offersPerGroup: 19, groupsFit: 8, activeGroups: 4, groupsWithoutReserve: 0, groupsAtRisk: [] });
  render(<QueryClientProvider client={new QueryClient()}><CapacityCard /></QueryClientProvider>);
  expect(await screen.findByText('2 números (você está aqui)')).toBeInTheDocument();
  expect(screen.getByText('até 8 grupos')).toBeInTheDocument();
  expect(screen.getByText('até 16 grupos')).toBeInTheDocument();
  expect(screen.getByText('seus números atendem até 8')).toBeInTheDocument();
  vi.restoreAllMocks();
});

it('reserva um número e usa até 80% do limite dos outros', () => {
  expect(groupsFor(1, 4, 200)).toBe(0);
  expect(groupsFor(2, 4, 200)).toBe(40);
  expect(groupsFor(4, 10, 200)).toBe(48);
});
