import React from 'react';
import { Link } from 'react-router-dom';
import { NAV_GROUPS } from '../nav/groups';
import { useShellContext } from '../nav/shell';

/**
 * Menu home at `/`. A pricing-studio directory of the six desks, not a
 * marketing landing page and not another tab row.
 */
export const WorkbenchHome: React.FC = () => {
  const { bootstrappedUsdCurve, bootstrappedEurCurve } = useShellContext();
  const productCount = NAV_GROUPS.reduce(
    (count, group) => count + group.items.length,
    0
  );
  const hasSession = bootstrappedUsdCurve != null || bootstrappedEurCurve != null;

  return (
    <div className="workbench-home">
      <div className="home-head">
        <div>
          <div className="empty-kicker">Pricing studio</div>
          <h1 className="home-title">Choose a desk</h1>
          <p className="home-sub muted">
            {productCount} workbenches grouped by desk. USD SOFR and EUR ESTR
            session curves stay attached across navigation.
          </p>
        </div>
        {hasSession && (
          <div className="home-session-row">
            {bootstrappedUsdCurve && (
              <span className="home-session-chip home-session-chip-usd">
                <span className="home-session-dot home-session-dot-usd" />
                USD SOFR · as of{' '}
                <span className="mono">{bootstrappedUsdCurve.evaluationDate}</span>
              </span>
            )}
            {bootstrappedEurCurve && (
              <span className="home-session-chip home-session-chip-eur">
                <span className="home-session-dot home-session-dot-eur" />
                EUR ESTR · as of{' '}
                <span className="mono">{bootstrappedEurCurve.evaluationDate}</span>
              </span>
            )}
          </div>
        )}
      </div>

      <div className="home-grid">
        {NAV_GROUPS.map((group) => (
          <section
            key={group.id}
            className="home-desk"
            aria-labelledby={`home-desk-${group.id}`}
          >
            <div className="home-desk-head">
              <h2 id={`home-desk-${group.id}`}>{group.label}</h2>
              <span className="home-desk-count mono">
                {group.items.length}{' '}
                {group.items.length === 1 ? 'product' : 'products'}
              </span>
            </div>
            <div className="home-product-list">
              {group.items.map((item) => (
                <Link
                  key={item.tab}
                  to={item.path}
                  className="home-product"
                >
                  <span className="home-product-text">
                    <span className="home-product-label">{item.label}</span>
                    <span className="home-product-desc">
                      {item.description}
                    </span>
                  </span>
                  <span className="home-product-arrow" aria-hidden="true">
                    →
                  </span>
                </Link>
              ))}
            </div>
          </section>
        ))}
      </div>
    </div>
  );
};
