import React, { useEffect, useRef, useState } from 'react';

export type ActiveTab =
  | 'curves'
  | 'convertibles'
  | 'bonds'
  | 'swaptions'
  | 'cds'
  | 'equity-trs'
  | 'xccy'
  | 'fx-forward'
  | 'sofr-capfloor'
  | 'options';

interface NavItem {
  tab: ActiveTab;
  label: string;
}

interface NavGroup {
  id: string;
  label: string;
  /** One item navigates directly; more than one opens a dropdown. */
  items: NavItem[];
}

/**
 * Desk-grouped navigation. Labels and tab ids are the same as the previous
 * flat tab row; this is presentation only and never changes what a
 * workbench receives.
 */
const GROUPS: NavGroup[] = [
  {
    id: 'curves',
    label: 'Curves',
    items: [{ tab: 'curves', label: 'Yield Curves' }],
  },
  {
    id: 'rates',
    label: 'Rates',
    items: [
      { tab: 'bonds', label: 'Fixed-Rate Bonds' },
      { tab: 'swaptions', label: 'Swaptions' },
      { tab: 'sofr-capfloor', label: 'SOFR Cap/Floor' },
    ],
  },
  {
    id: 'credit',
    label: 'Credit',
    items: [{ tab: 'cds', label: 'CDS' }],
  },
  {
    id: 'equity',
    label: 'Equity',
    items: [{ tab: 'equity-trs', label: 'Equity TRS' }],
  },
  {
    id: 'fx',
    label: 'FX',
    items: [
      { tab: 'xccy', label: 'XCCY' },
      { tab: 'fx-forward', label: 'FX Forward' },
    ],
  },
  {
    id: 'labs',
    label: 'Labs',
    items: [
      { tab: 'convertibles', label: 'Convertibles' },
      { tab: 'options', label: 'Option Engine Lab' },
    ],
  },
];

interface WorkbenchNavProps {
  activeTab: ActiveTab;
  onSelect: (tab: ActiveTab) => void;
}

export const WorkbenchNav: React.FC<WorkbenchNavProps> = ({
  activeTab,
  onSelect,
}) => {
  const [openGroup, setOpenGroup] = useState<string | null>(null);
  const navRef = useRef<HTMLElement | null>(null);
  const triggerRefs = useRef<Record<string, HTMLButtonElement | null>>({});

  // Click-outside and Escape close the one open menu. The listener is
  // attached only while a menu is open, and the trigger regains focus when
  // Escape dismisses the menu.
  useEffect(() => {
    if (!openGroup) return;

    const onPointerDown = (event: MouseEvent) => {
      if (navRef.current && !navRef.current.contains(event.target as Node)) {
        setOpenGroup(null);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return;
      const trigger = triggerRefs.current[openGroup];
      setOpenGroup(null);
      trigger?.focus();
    };

    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [openGroup]);

  const select = (next: ActiveTab) => {
    onSelect(next);
    setOpenGroup(null);
  };

  return (
    <nav className="workbench-nav" aria-label="Pricing modules" ref={navRef}>
      {GROUPS.map((group) => {
        const multi = group.items.length > 1;
        const currentItem = group.items.find((item) => item.tab === activeTab);
        const activeGroup = currentItem != null;
        const isOpen = openGroup === group.id;
        const menuId = `workbench-menu-${group.id}`;
        const label =
          multi && currentItem
            ? `${group.label} · ${currentItem.label}`
            : group.label;
        const triggerClass = [
          'workbench-menu-trigger',
          activeGroup ? 'active' : '',
          isOpen ? 'open' : '',
        ]
          .filter(Boolean)
          .join(' ');

        return (
          <div
            key={group.id}
            className={`workbench-menu ${activeGroup ? 'current' : ''}`}
          >
            <button
              type="button"
              className={triggerClass}
              aria-haspopup={multi ? 'menu' : undefined}
              aria-expanded={multi ? isOpen : undefined}
              aria-controls={multi ? menuId : undefined}
              aria-current={!multi && activeGroup ? 'page' : undefined}
              onClick={() =>
                multi
                  ? setOpenGroup((prev) => (prev === group.id ? null : group.id))
                  : select(group.items[0].tab)
              }
              ref={(node) => {
                triggerRefs.current[group.id] = node;
              }}
            >
              <span>{label}</span>
              {multi && (
                <span className="workbench-menu-caret" aria-hidden="true">
                  ▾
                </span>
              )}
            </button>

            {multi && isOpen && (
              <div
                className="workbench-menu-dropdown"
                id={menuId}
                role="menu"
                aria-label={`${group.label} workbenches`}
              >
                {group.items.map((item) => {
                  const current = item.tab === activeTab;
                  return (
                    <button
                      key={item.tab}
                      type="button"
                      role="menuitem"
                      className={`workbench-menu-item ${
                        current ? 'active' : ''
                      }`}
                      aria-current={current ? 'page' : undefined}
                      onClick={() => select(item.tab)}
                    >
                      <span>{item.label}</span>
                      {current && (
                        <span
                          className="workbench-menu-check"
                          aria-hidden="true"
                        >
                          ●
                        </span>
                      )}
                    </button>
                  );
                })}
              </div>
            )}
          </div>
        );
      })}
    </nav>
  );
};
