import React, { useEffect, useRef, useState } from 'react';
import { ResponsiveContainer } from 'recharts';

/**
 * Wraps Recharts ResponsiveContainer with ResizeObserver dimension tracking so
 * charts never mount with -1x-1 or 0x0 dimensions during transitions or layout changes.
 */
export default function ResponsiveChartContainer({
    children,
    className = 'w-full',
    minHeight = 200,
    minWidth = 0,
    debounce = 50,
    style,
}) {
    const containerRef = useRef(null);
    const [dimensions, setDimensions] = useState({ width: 0, height: 0 });

    useEffect(() => {
        const element = containerRef.current;
        if (!element) return undefined;

        const measure = () => {
            const rect = element.getBoundingClientRect();
            const nextWidth = Math.floor(rect.width);
            const nextHeight = Math.floor(rect.height);

            if (nextWidth > 0 && nextHeight > 0) {
                setDimensions((prev) =>
                    prev.width === nextWidth && prev.height === nextHeight
                        ? prev
                        : { width: nextWidth, height: nextHeight }
                );
            } else {
                setDimensions((prev) =>
                    prev.width === 0 && prev.height === 0 ? prev : { width: 0, height: 0 }
                );
            }
        };

        measure();

        let observer;
        if (typeof ResizeObserver !== 'undefined') {
            observer = new ResizeObserver(() => {
                measure();
            });
            observer.observe(element);
        }

        window.addEventListener('resize', measure);
        return () => {
            observer?.disconnect();
            window.removeEventListener('resize', measure);
        };
    }, []);

    const isReady = dimensions.width > 0 && dimensions.height > 0;

    return (
        <div
            ref={containerRef}
            className={`w-full min-w-0 ${className}`}
            style={{ minHeight, ...style }}
        >
            {isReady ? (
                <ResponsiveContainer
                    width="100%"
                    height="100%"
                    minWidth={minWidth}
                    minHeight={minHeight}
                    initialDimension={dimensions}
                    debounce={debounce}
                >
                    {children}
                </ResponsiveContainer>
            ) : null}
        </div>
    );
}
