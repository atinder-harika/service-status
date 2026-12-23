import type { ServiceCheck, ServiceGroup } from '../types';
import { API_BASE_URL } from '../config/constants';

export async function fetchServices(): Promise<ServiceCheck[]> {
  const response = await fetch(`${API_BASE_URL}/api/services`);
  if (!response.ok) throw new Error(`The API answered with HTTP ${response.status}`);
  const groups: ServiceGroup[] = await response.json();
  return groups.flatMap((group) => group.checks);
}
