import React, { useEffect, useRef, useState } from 'react';
import { NavLink, useLocation } from 'react-router-dom';
import {
  NAV_GROUPS,
  NAV_ITEMS_BY_PATH,
  normalizePath,
} from '../nav/groups';

/**
 * Desk-grouped navigation for the App shell. Single-item groups are direct
 * links; multi-item groups open a click-only dropdown whose entries are real
 * links. On `/` no product group is current.
 */
export const WorkbenchNav: React.FC = () => {
  const { pathname } = useLocation();
  const currentPath = normalizePath(pathname);
  const currentItem = NAV_ITEMS_BY_PATH[currentPath] ?? null;
  const [openGroup, setOpenGroup] = useState<string | null>(null);
  const navRef = useRef<HTMLElement | null>(null);
  const triggerRefs = useRef<Record<string, HTMLButtonElement | null>>({});

  // A route change (link, back/forward) always leaves the menu closed.
  useEffect(() => {
    setOpenGroup(null);
  }, [currentPath]);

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

  return (
    <nav className="workbench-nav" aria-label="Pricing modules" ref={navRef}>
      {NAV_GROUPS.map((group) => {
        const multi = group.items.length > 1;
        const currentInGroup =
          group.items.find((item) => item.path === currentPath) ?? null;
        const activeGroup = currentInGroup != null;
        const isOpen = openGroup === group.id;
        const menuId = `workbench-menu-${group.id}`;
        const label =
          multi && currentInGroup
            ? `${group.label} · ${currentInGroup.label}`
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
            {multi ? (
              <button
                type="button"
                className={triggerClass}
                aria-haspopup="menu"
                aria-expanded={isOpen}
                aria-controls={menuId}
                onClick={() =>
                  setOpenGroup((prev) => (prev === group.id ? null : group.id))
                }
                ref={(node) => {
                  triggerRefs.current[group.id] = node;
                }}
              >
                <span>{label}</span>
                <span className="workbench-menu-caret" aria-hidden="true">
                  ▾
                </span>
              </button>
            ) : (
              <NavLink
                to={group.items[0].path}
                end
                className={({ isActive }) =>
                  `workbench-menu-trigger${isActive ? ' active' : ''}`
                }
              >
                {group.label}
              </NavLink>
            )}

            {multi && isOpen && (
              <div
                className="workbench-menu-dropdown"
                id={menuId}
                role="menu"
                aria-label={`${group.label} workbenches`}
              >
                {group.items.map((item) => {
                  const current = currentItem?.tab === item.tab;
                  return (
                    <NavLink
                      key={item.tab}
                      to={item.path}
                      end
                      role="menuitem"
                      className={({ isActive }) =>
                        `workbench-menu-item${isActive ? ' active' : ''}`
                      }
                      onClick={() => setOpenGroup(null)}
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
                    </NavLink>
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
