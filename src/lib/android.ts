// Whether this is the Android app's build (`vite build --mode android`). Known when
// building, so the website's bundle drops whatever hangs off it.
export const android = import.meta.env.MODE === 'android'
