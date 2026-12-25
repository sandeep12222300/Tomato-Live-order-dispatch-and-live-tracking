/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,jsx}'],
  theme: {
    extend: {
      colors: {
        tomato: {
          50: '#fff1f2',
          100: '#ffe1e4',
          200: '#ffc7cd',
          500: '#ef4444',
          600: '#e23744',
          700: '#c82633',
          800: '#a31f2b',
        },
      },
      fontFamily: {
        sans: ['Inter', 'system-ui', '-apple-system', 'Segoe UI', 'sans-serif'],
      },
    },
  },
  plugins: [],
};
