# Wiki source

These Markdown files are the Epoch wiki. `tools/build_wiki.py` turns them into the wiki pages on the website (https://lionblaze55.github.io/epoch/wiki/), using the layout in `tools/wiki-template.html` and the page list in `_Sidebar.md`. The `.html` files next to them are generated, so edit the `.md` files. The **Website** workflow rebuilds the pages whenever these files change on `main`.

Links between pages use `Page-Name.md`, so they also work when reading the files here on GitHub; the build turns them into links to the web pages. `tools/check_docs.py` checks that every link points at a page and heading that exist.

Start at [Home.md](Home.md).
