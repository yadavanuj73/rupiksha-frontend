import { useEffect, useState } from 'react';

/**
 * Tracks a CSS media query reactively across viewport resizes and orientation changes.
 */
export function useMediaQuery(query) {
    const getMatches = () => {
        if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
            return false;
        }
        return window.matchMedia(query).matches;
    };

    const [matches, setMatches] = useState(getMatches);

    useEffect(() => {
        if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
            return undefined;
        }

        const mediaQueryList = window.matchMedia(query);
        const onChange = (event) => setMatches(event.matches);

        setMatches(mediaQueryList.matches);

        if (typeof mediaQueryList.addEventListener === 'function') {
            mediaQueryList.addEventListener('change', onChange);
            return () => mediaQueryList.removeEventListener('change', onChange);
        }

        mediaQueryList.addListener(onChange);
        return () => mediaQueryList.removeListener(onChange);
    }, [query]);

    return matches;
}
