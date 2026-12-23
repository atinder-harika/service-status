export type ServiceStatus = 'Operational' | 'Degraded' | 'Maintenance' | 'Down' | 'Unknown';

export interface ServiceCheck {
  id: number;
  name: string;
  url: string;
  checkType: string;
  currentStatus: ServiceStatus;
  lastCheckedAt: string | null;
  /** How long the check took. Null when the service is down or not checked yet. */
  responseMs: number | null;
}

export interface ServiceGroup {
  title: string;
  checks: ServiceCheck[];
  status: ServiceStatus;
}
