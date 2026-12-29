# Web fixture

A stand-in for the frontend's build output (`frontend/dist`), used by the backend tests through
`nexus.web.root=classpath:/web-fixture/`. It keeps the backend suites independent of Node: they
prove how pages and their files are delivered (routes, headers, caching, refusals), never what the
real pages contain. The real build is exercised in a browser by the frontend's own suites and by
the runtime checks against the container image.

`not-found.html`, `sign-in-failed.html` and `unavailable.html` stand in for the documents a person
receives when an address cannot be answered (`ErrorPage`). They have no address either.

`unlisted.html` is deliberately outside the page catalog (`StaticPage`): the tests use it to prove
that a document present in the build but not in the catalog is not reachable.
