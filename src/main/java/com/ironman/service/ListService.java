package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.identity.ListWordRequest;
import com.ironman.dto.identity.ListsResponse;
import com.ironman.model.ListWord;
import com.ironman.repository.ListWordRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The lists of the office: the kinds of expenses, and what can be seen on a piece. A word is never deleted, because old entries have it. */
@Service
@RequiredArgsConstructor
public class ListService {
  private static final int LONGEST_CODE = 50;

  private final ListWordRepository words;
  private final HistoryService historyService;

  @Transactional(readOnly = true)
  public List<ListWord> of(String list) {
    return words.findAllByOrderByListAscDisplayOrderAscNameAsc().stream().filter(word -> word.getList().equals(list)).toList();
  }

  /** What somebody has chosen, in the order of the list. */
  List<ListWord> chosen(String list, Collection<String> codes) {
    var found = of(list).stream().filter(word -> word.isActive() && codes.contains(word.getCode())).toList();
    if (found.size() < Set.copyOf(codes).size()) {
      throw new BadRequestException("This cannot be chosen any more. Please load the page again.");
    }
    return found;
  }

  @Transactional(readOnly = true)
  public ListsResponse forTheOffice() {
    Map<String, String> names = words.findAll().stream().collect(Collectors.toMap(word -> idOf(word.getList(), word.getCode()), ListWord::getName));
    return new ListsResponse(shown(ListWord.EXPENSE), shown(ListWord.MARK), historyService.last(Set.of("list"), names));
  }

  /** @param code empty: a new word */
  @Transactional
  public ListsResponse save(String list, String code, ListWordRequest request) {
    if (!Set.of(ListWord.EXPENSE, ListWord.MARK).contains(list)) {
      throw new NotFoundException("List not found");
    }
    ListWord word = code == null ? new ListWord() : words.findById(new ListWord.Key(list, code)).orElseThrow(() -> new NotFoundException("Entry not found"));
    if (words.existsWithName(list, code == null ? "" : code, request.name().trim(), request.nameBn().trim())) {
      throw new BadRequestException("This stands in the list already.");
    }
    if (word.isFixed() && !request.offered()) {
      throw new BadRequestException("The system uses this itself, so it cannot be switched off.");
    }
    if (code == null) {
      word.setList(list);
      word.setCode(freeCode(list, request.name()));
    }
    Object[] before = {word.getName(), word.getNameBn(), code == null ? null : word.isActive()};
    word.setName(request.name().trim());
    word.setNameBn(request.nameBn().trim());
    word.setActive(request.offered());
    word.setDisplayOrder(request.displayOrder());
    words.saveAndFlush(word);
    Object[] after = {word.getName(), word.getNameBn(), word.isActive()};
    String[] what = {"name", "name_bn", "offered"};
    for (int i = 0; i < what.length; i++) {
      historyService.changedIfOther("list", idOf(list, word.getCode()), what[i], before[i], after[i], request.reason());
    }
    return forTheOffice();
  }

  private List<ListsResponse.Word> shown(String list) {
    return of(list).stream().map(word -> new ListsResponse.Word(word.getCode(), word.getName(), word.getNameBn(), word.isFixed(), word.isActive(), word.getDisplayOrder())).toList();
  }

  private String freeCode(String list, String name) {
    String word = codeOf(name);
    String code = word;
    for (int i = 2; words.existsById(new ListWord.Key(list, code)); i++) {
      code = word + "_" + i;
    }
    return code;
  }

  /** "Carpet wash" is "carpet_wash". Without any English letter it is "own". */
  static String codeOf(String name) {
    String code = name.toLowerCase().replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    return code.isEmpty() ? "own" : code.substring(0, Math.min(code.length(), LONGEST_CODE));
  }

  private static String idOf(String list, String code) {
    return list + "/" + code;
  }
}
