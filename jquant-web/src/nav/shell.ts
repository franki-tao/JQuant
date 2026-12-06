import { useOutletContext } from 'react-router-dom';
import type { OisBootstrapRequest } from '../types/api';

/**
 * Session state owned by the App layout. Child routes read it through the
 * router Outlet context, so navigating never re-bootstraps or drops the
 * last successfully bootstrapped USD SOFR / EUR ESTR curves.
 */
export interface ShellContext {
  /** USD + SOFR only. Rates / credit / equity desks bind this slot. */
  bootstrappedUsdCurve: OisBootstrapRequest | null;
  /** EUR + ESTR only. FX desks (XCCY / FX Forward / FX Swap) require it. */
  bootstrappedEurCurve: OisBootstrapRequest | null;
  onCurveBootstrapped: (request: OisBootstrapRequest) => void;
}

export const useShellContext = () => useOutletContext<ShellContext>();
