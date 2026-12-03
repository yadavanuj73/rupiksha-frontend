import { useEffect } from 'react';

let activeScrollLocks = 0;

/**
 * Locks background page scrolling while a mobile drawer or modal is active,
 * restoring scrolling safely when the last lock unmounts or closes.
 */
export function useBodyScrollLock(isLocked) {
    useEffect(() => {
        if (!isLocked || typeof document === 'undefined') return undefined;

        activeScrollLocks += 1;
        if (activeScrollLocks === 1) {
            document.documentElement.classList.add('rp-scroll-locked');
            document.body.classList.add('rp-scroll-locked');
        }

        return () => {
            activeScrollLocks = Math.max(0, activeScrollLocks - 1);
            if (activeScrollLocks === 0) {
                document.documentElement.classList.remove('rp-scroll-locked');
                document.body.classList.remove('rp-scroll-locked');
            }
        };
    }, [isLocked]);
}

export default useBodyScrollLock;
