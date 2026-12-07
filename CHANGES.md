# Changes

- Missing static resources such as `/favicon.ico` return 404 without being logged as unexpected errors.
- The page declares an inline SVG tab icon, preventing the browser from requesting a missing favicon.
- An API test verifies that `/favicon.ico` returns 404.
