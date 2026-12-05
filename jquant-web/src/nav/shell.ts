import { useOutletContext } from 'react-router-dom';
import type { OisBootstrapRequest } from '../types/api';

/**
 * Session state owned by the App layout. Child routes read it through the
 * router Outlet context, so navigating never re-bootstraps or drops the
 * last successfully bootstrapped curve.
 */
export interface ShellContext {
  bootstrappedCurve: OisBootstrapRequest | null;
  onCurveBootstrapped: (request: OisBootstrapRequest) => void;
}

export const useShellContext = () => useOutletContext<ShellContext>();
